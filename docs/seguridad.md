# Decisiones de seguridad de la API

Aquí explico qué protejo, de quién, cómo lo hago y qué alternativas descarté. Las garantías contra dobles reservas están aparte, en [concurrencia.md](concurrencia.md).

## Modelo de amenazas

| Qué protejo | De quién o de qué | Defensa principal |
|---|---|---|
| Contraseñas | Quien consiga una copia de la base | BCrypt con sal |
| Cuentas | Quien prueba contraseñas por fuerza bruta | Límite de peticiones y respuesta de login uniforme |
| Sesiones | Quien robe un token | Access token corto y refresh token rotado con detección de reutilización |
| Datos de cada negocio | Otro negocio que usa la misma plataforma | Comprobación de propietario |
| Reservas de cada cliente | Otro cliente que recorre ids | Comprobación de acceso, con 404 sobre lo ajeno |
| Rol de administrador | Quien se registra pidiéndolo | El registro público no lo admite |
| Disponibilidad del servicio | Ráfagas de peticiones desde una IP | Límite de peticiones por cupos, compartido en Redis |
| Secretos | Quien lea el repositorio | Variables de entorno; el `.env` no se versiona |

Queda fuera de este modelo un atacante con acceso al servidor o a sus variables de entorno.

## Autenticación

### Contraseñas

Guardo solo el hash BCrypt. BCrypt es lento a propósito y añade una sal aleatoria a cada hash, así que dos usuarios con la misma contraseña tienen hashes distintos y probar candidatas contra una copia de la base sale caro. Uso el coste por defecto (10). Admito como máximo 72 bytes en UTF-8, tanto al registrarse como al iniciar sesión, porque BCrypt no lee más: una contraseña con «ñ», tildes o emojis llega a ese tope con menos de 72 caracteres.

El login responde lo mismo («Credenciales incorrectas») si el email no existe o si la contraseña está mal, y ejecuta BCrypt en los dos casos para que el tiempo de respuesta tampoco los distinga.

### Access token (JWT)

Es un JWT firmado con HS256, dura 15 minutos y lleva solo el id del usuario y su rol. El payload va codificado, no cifrado: cualquiera con el token puede leerlo, y por eso no incluyo datos sensibles.

- La clave llega en `JWT_SECRET` y la API no arranca si tiene menos de 32 bytes.
- Solo acepto HS256. Con una clave larga, la librería admitiría también HS384 y HS512, así que los quito de forma explícita. Los tokens sin firma se rechazan.
- El servidor no guarda sesiones. Como el token viaja en la cabecera `Authorization` y no en una cookie, el navegador no lo envía por su cuenta y desactivo la protección CSRF.

### Refresh token

Son 256 bits aleatorios sin significado. Dura 7 días y sirve una sola vez.

- En la base guardo su SHA-256. No necesito un hash lento porque un valor así no se puede adivinar, y sí necesito uno determinista para buscarlo.
- Cada inicio de sesión abre una *familia*. Al renovar, revoco el token usado y entrego otro de la misma familia.
- Si llega un token ya revocado, alguien tiene una copia: revoco la familia entera. Esa revocación se guarda aunque la petición termine en 401 (`noRollbackFor`).
- Dos renovaciones simultáneas se ordenan bloqueando la fila del usuario (`FOR UPDATE`).
- Al renovar, el rol se lee de la base, de modo que un cambio de rol se aplica en el siguiente access token.

### Alternativas que descarté

| Alternativa | Por qué no |
|---|---|
| Sesiones en el servidor con cookie | Permiten revocar al instante, pero obligan a consultar o compartir el estado en cada petición y a protegerse de CSRF. |
| Access token opaco consultado en la base | Revocable, a cambio de una consulta en cada petición. Lo reservo para el refresh token, que se usa poco. |
| JWT de larga duración sin refresh | Más simple, pero un token robado valdría días y no habría forma de cortarlo. |
| RS256 | Tiene sentido cuando varios servicios verifican y solo uno firma. Aquí una sola API hace ambas cosas. |
| Proveedor externo (Auth0, Keycloak) | Es lo que consideraría en un producto con más requisitos. En este proyecto quería implementar y entender el flujo. |

## Autorización

### Rol y propiedad

El rol decide qué tipo de operaciones puede hacer alguien; la propiedad, sobre cuáles.

| Operación | Quién |
|---|---|
| Registro, login, renovación y cierre de sesión; health check y Swagger | Cualquiera |
| Consultar negocios, servicios, recursos, horarios y disponibilidad (`GET`) | Cualquiera |
| Crear un negocio | `NEGOCIO`, `ADMIN` |
| Gestionar un negocio y sus servicios, recursos y horarios; listar sus reservas | Su propietario, `ADMIN` |
| Reservar | Cualquier usuario autenticado |
| Ver, cancelar y reprogramar una reserva | Su cliente, el propietario del negocio, `ADMIN` |

- **Cerrado por defecto:** enumero las rutas públicas una a una y cualquier ruta nueva exige, como mínimo, estar autenticado.
- **El método importa:** una regla limitada a `GET` dejaba pasar `HEAD`, que Spring atiende con el mismo controlador. Por eso sobre las reservas de un negocio abro solo `POST` y exijo rol para todo lo demás.
- **404 sobre lo ajeno:** un 403 confirmaría que ese id existe.
- **La identidad sale del token:** el propietario y el cliente nunca se leen del cuerpo de la petición.

### Aislamiento entre negocios

Los datos comparten base y tablas. El aislamiento se apoya en tres capas:

1. Las rutas cuelgan de `/negocios/{negocioId}` y las consultas buscan por `(id, negocioId)`.
2. `AccesoANegocios` es el único sitio que decide quién gestiona un negocio.
3. La base de datos impide, con claves foráneas compuestas, que una reserva mezcle datos de negocios distintos.

Todo negocio tiene propietario y toda reserva tiene cliente (`NOT NULL`).

### El primer administrador

Se crea al arrancar desde `ADMIN_EMAIL` y `ADMIN_PASSWORD`, solo si no existe ninguno. Si el email ya pertenece a una cuenta, no la asciendo: quien la registró no tiene por qué ser quien administra.

## Límite de peticiones

Uso un token bucket cuyo estado vive en Redis, de modo que todas las instancias cuentan sobre los mismos contadores y no se pierden al reiniciar. Gastar una ficha es un único script Lua: Redis lo ejecuta entero sin atender nada más, así que dos instancias no pueden gastar la misma ficha entre leer y escribir. Cada cubo caduca al minuto sin uso, cuando ya estaría lleno.

**Por IP**, con tres cupos independientes:

| Cupo | Por minuto | Qué protege |
|---|---|---|
| Login y registro | 10 | Que no se prueben contraseñas en masa |
| Renovación de sesión | 30 | La base de datos: cada renovación bloquea y escribe |
| Resto de la API | 120 | El uso abusivo en general |

**Por identidad**, además del de IP, para quien reparte sus intentos entre muchas direcciones:

| Cupo | Por minuto | Identidad |
|---|---|---|
| Login | 5 | El par (email, IP) |
| Renovación | 10 | La sesión (la familia del refresh token) |

La identidad del login es el par y no solo el email a propósito. Con un límite solo por email, cualquiera podría enviar intentos a nombre de otra persona, gastar su cupo y dejarla sin poder entrar: convertiría el límite en un arma contra la cuenta. Con el par, esos intentos solo gastan el cupo del atacante y la víctima sigue entrando desde su IP. El email se normaliza a minúsculas antes de contar y la clave en Redis es su huella SHA-256, para que los correos no queden en claro. La renovación se limita por sesión porque esa identidad solo la conoce quien tiene un token válido; un token desconocido no tiene sesión y lo frena el límite por IP. La comprobación va antes de BCrypt y de la base de datos, para que un intento rechazado no cueste trabajo.

El health check queda fuera. Al superar un cupo respondo 429 con `Retry-After`. No leo `X-Forwarded-For`, porque cualquier cliente puede inventarlo.

### Si Redis no responde

Elegí degradar y no rechazar ni dejar pasar. Cuando Redis falla, cada instancia cuenta con un limitador en memoria con los mismos cupos: el límite sigue existiendo, pero vuelve a multiplicarse por el número de instancias y se pierde al reiniciar. La alternativa de dejar pasar sin límite permitiría anular la protección del login a quien consiga tumbar Redis; la de responder 503 haría que una caída de Redis dejara fuera a todo el mundo. Tras el primer fallo no insisto en Redis durante 10 segundos, porque con el timeout de 2 s cada petición esperaría ese tiempo antes de usar el respaldo. Pasada la pausa vuelvo a intentarlo y, si Redis ya responde, los contadores compartidos se reanudan; lo contado mientras tanto en memoria se descarta. Cada caída deja un aviso en el log.

## Errores y exposición

- Los errores siguen Problem Details (RFC 9457). Un fallo inesperado devuelve un 500 genérico, sin detalles internos.
- De Actuator expongo solo `health` e `info`, sin detalles de salud.
- En Docker Compose los puertos se publican solo en `127.0.0.1` y la API corre con un usuario sin privilegios.

## Cómo lo verifico

Las pruebas cubren, entre otras cosas, tokens manipulados, caducados, sin firma o con otro algoritmo; la reutilización de un refresh token y las renovaciones simultáneas; los permisos por rol; el aislamiento entre dos dueños y entre dos clientes, y los cupos del límite de peticiones.

## Limitaciones conocidas y qué haría después

- **Un access token ya emitido no se puede revocar antes de que caduque:** si se filtra un JWT, si un usuario cierra sesión (`POST /auth/logout`) o si le cambio el rol en la base, ese token sigue siendo válido hasta 15 minutos (`JWT_EXPIRACION_MINUTOS`), porque `JwtAuthenticationFilter` solo comprueba la firma y la expiración sin consultar el servidor. Tampoco existe todavía un endpoint para cerrar todas las sesiones de un usuario ni un estado de cuenta deshabilitada. Para resolverlo añadiría una lista de revocación en Redis (por `jti` del token o por `usuarioId` con un instante de corte, con TTL de 15 minutos) o bajaría la vida del JWT a 5 minutos. El precio es perder la verificación puramente sin estado (una lectura a Redis por petición) o aumentar la carga de renovaciones sobre PostgreSQL.

- **El registro revela si un correo ya existe:** a diferencia del login, que devuelve el mismo 401 y ejecuta BCrypt siempre, `POST /auth/registro` responde 409 («Ya existe un usuario con ese email»). Quien quiera comprobar si una dirección está registrada puede usar este endpoint, frenado solo por el límite de 10 peticiones por minuto por IP. Para evitarlo respondería siempre 202 y confirmaría la cuenta por correo electrónico en segundo plano (avisando por esa vía si ya existía). El precio es perder el registro inmediato y depender de un servicio de correo y colas asíncronas.

- **La tabla `refresh_token` crece sin límite y una sesión activa no caduca nunca:** ni la rotación ni el cierre de sesión borran filas; solo rellenan `revocado_en`. Con el tiempo, la tabla y sus índices acumularán tokens caducados y revocados. Además, cada renovación concede otros 7 días desde el momento actual, así que un cliente activo puede mantener una misma familia viva indefinidamente. Para resolverlo añadiría una tarea periódica que borre por lotes las filas caducadas o revocadas hace más de unos días (conservando un margen para seguir detectando reutilizaciones recientes) y un tope absoluto por familia (por ejemplo, 30 días desde el login inicial). El precio es operar una tarea programada y pedir al usuario volver a iniciar sesión al cumplirse el tope.

- **El límite sigue sin estar listo para un proxy ni frena un ataque muy repartido:** `request.getRemoteAddr()` devuelve la IP del balanceador si hay uno delante, de modo que todos los clientes comparten un solo cupo y se bloquean entre sí; incluso sin proxy, varios clientes tras el mismo NAT (por ejemplo, la wifi de un negocio) comparten el cupo de 10/min de login y 30/min de renovación. Además, quien pruebe contraseñas contra un mismo correo desde muchas IP distintas solo se ve frenado por el límite de cada IP: el límite por (email, IP) no lo detiene, a cambio de que nadie pueda bloquear la cuenta de otra persona. Para resolverlo configuraría Spring para leer la IP real solo desde el proxy de confianza (`server.forward-headers-strategy`) y añadiría una señal global por correo que no bloquee, por ejemplo exigir un desafío (CAPTCHA) o avisar al dueño de la cuenta tras muchos fallos. El precio es configuración específica por entorno de despliegue y una pieza más en el flujo de login.
- **Redis está en la ruta crítica de cada petición:** el límite compartido añade una ida y vuelta a Redis por petición. Con Redis caído el respaldo en memoria mantiene el servicio, pero con contadores por instancia. Los relojes de las instancias deben estar sincronizados: el instante que usa el script lo aporta cada instancia, y una con el reloj atrasado repondría fichas de menos y una adelantada de más.

- **Rotar `JWT_SECRET` invalida de golpe todos los access tokens activos:** `JwtService` firma y verifica con una única clave simétrica cargada al arrancar, así que cambiarla por rutina o ante una sospecha de filtración fuerza un 401 a todos los tokens vivos hasta que los clientes renueven. Para rotar sin cortes añadiría el encabezado `kid` al JWT y aceptaría temporalmente dos claves en verificación (la nueva y la anterior durante 15 minutos) firmando solo con la nueva. El precio es gestionar dos secretos en configuración y retirar el antiguo tras la ventana de transición.
