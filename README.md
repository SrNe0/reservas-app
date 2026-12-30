# reservas-app

[![CI](https://github.com/SrNe0/reservas-app/actions/workflows/ci.yml/badge.svg)](https://github.com/SrNe0/reservas-app/actions/workflows/ci.yml)

Aplicación web full stack para que pequeños negocios gestionen reservas y turnos en línea, y sus clientes reserven sin llamadas ni mensajes.

## El problema

Muchos negocios pequeños, como barberías, consultorios o canchas, todavía manejan su agenda por WhatsApp, llamadas o una libreta. Eso provoca turnos perdidos, dobles reservas cuando dos personas piden el mismo horario y clientes que no llegan porque nadie les recordó la cita. Además, el dueño no tiene datos para saber qué servicios se piden más o en qué horarios hay más demanda.

Construí reservas-app para resolver eso: cada negocio publica sus servicios y horarios, y los clientes reservan solo en los turnos que realmente están libres.

## Retos técnicos

- **Concurrencia:** garantizar cero dobles reservas cuando varias personas intentan tomar el mismo turno al mismo tiempo.
- **Multi-tenant:** varios negocios en un mismo sistema, cada uno con acceso únicamente a sus datos.
- **Asincronía:** recordatorios y tareas en segundo plano, fuera del ciclo de la petición.
- **Seguridad:** autenticación con JWT, roles (administrador, negocio, cliente) y límite de peticiones.
- **Observabilidad:** métricas, logs estructurados y dashboards para saber qué pasa en producción.
- **Orquestación:** despliegue en Kubernetes con autoescalado.

## Stack

| Capa | Tecnología |
|---|---|
| Backend | Java 21, Spring Boot 4, Spring Security, Spring Data JPA, Maven |
| Base de datos | PostgreSQL, Flyway |
| Caché y colas | Redis |
| Frontend | React, TypeScript, Vite, Tailwind CSS |
| Pruebas | JUnit 5, Testcontainers, Playwright, k6 |
| Observabilidad | Prometheus, Loki, Grafana |
| Infraestructura | Docker Compose, GitHub Actions, Kubernetes, Helm |

## Demo

Próximamente.

## Capturas

Próximamente.

## Arquitectura

Próximamente.

## Cómo correrlo

Requisitos: Docker con Docker Compose.

```
cp .env.example .env
docker compose up -d --build
```

En Windows con PowerShell o CMD usa `copy .env.example .env`. Edita el `.env` si quieres cambiar las contraseñas o los puertos.

`JWT_SECRET` es la clave con la que la API firma los tokens y es obligatoria: `docker compose` no arranca sin ella. El valor de `.env.example` es solo un ejemplo; genera el tuyo (mínimo 32 caracteres) y no lo subas nunca. En PowerShell:

```
$b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Fill($b); [Convert]::ToBase64String($b)
```

En Linux, macOS o Git Bash: `openssl rand -base64 48`.

- API: http://localhost:8080
- Health check: http://localhost:8080/actuator/health
- PostgreSQL: `127.0.0.1:5432` (usuario y base definidos en `.env`)
- Redis: `127.0.0.1:6379`
- Mailpit, donde se ven los correos que envía la API en local: http://localhost:8025

Redis y el correo se tratan como dependencias degradables: si se caen, la API sigue saludable y reservando.

Cada reserva recibe un recordatorio por correo 24 horas antes, con la fecha y la hora en la zona del negocio. Un trabajador lo envía desde una cola en Redis; el diseño y los casos de fallo están en [docs/recordatorios.md](docs/recordatorios.md). El remitente se cambia con `CORREO_REMITENTE` y el servidor SMTP, con las variables `SPRING_MAIL_*` (en Compose apunta a Mailpit).

La consulta de turnos libres (`GET .../disponibilidad`) se cachea en Redis durante 2 minutos como máximo y se invalida al reservar, cancelar o reprogramar. Crear una reserva nunca consulta la caché: siempre calcula contra PostgreSQL. Si Redis falla, la consulta se sigue calculando. Las decisiones, las alternativas descartadas y las limitaciones están en [docs/cache-disponibilidad.md](docs/cache-disponibilidad.md).

Para detener todo conservando los datos: `docker compose down`. Agregar `-v` borra también el volumen de PostgreSQL.

### Solo el backend, sin levantar la API en Docker

Requisitos: JDK 21 y la base de datos y Redis en marcha. No hace falta instalar Maven porque el proyecto incluye el Maven Wrapper.

```
docker compose up -d db redis mailpit
cd backend
SPRING_DATASOURCE_PASSWORD=<la de tu .env> JWT_SECRET=<la de tu .env> ./mvnw spring-boot:run
```

Mailpit recibe el correo en `127.0.0.1:1025`. En Windows usa `.\mvnw.cmd` y define las variables antes (`$env:SPRING_DATASOURCE_PASSWORD="..."` y `$env:JWT_SECRET="..."` en PowerShell).

### Logs y seguimiento de una petición

Con `docker compose up` los logs salen en JSON, una línea por evento (formato `logstash`, con `LOGGING_STRUCTURED_FORMAT_CONSOLE`), para que se puedan filtrar por campo. Con `./mvnw spring-boot:run` siguen en texto legible.

Cada petición lleva un identificador: la API lo devuelve en la cabecera `X-Request-Id`, aparece como `peticionId` en todas las líneas de log de esa petición y también en el cuerpo de cualquier error. Si envías tu propio `X-Request-Id` lo conservo, siempre que tenga hasta 64 caracteres entre letras, dígitos, punto, guion y guion bajo; si no cumple, genero uno nuevo. Así puedes reportar un fallo con su identificador y buscarlo con `docker compose logs api | grep <id>`.

## API

La documentación interactiva está en Swagger UI: http://localhost:8080/swagger-ui/index.html

| Recurso | Rutas |
|---|---|
| Negocios | `/negocios`, `/negocios/{id}` |
| Servicios | `/negocios/{negocioId}/servicios`, `/negocios/{negocioId}/servicios/{id}` |
| Recursos (barbero, cancha, consultorio) | `/negocios/{negocioId}/recursos`, `/negocios/{negocioId}/recursos/{id}` |
| Horarios de atención | `/negocios/{negocioId}/horarios`, `/negocios/{negocioId}/horarios/{id}` |
| Disponibilidad (solo `GET`) | `/negocios/{negocioId}/recursos/{recursoId}/disponibilidad?servicioId=N&fecha=AAAA-MM-DD` |
| Reservas | `/negocios/{negocioId}/reservas`, `/negocios/{negocioId}/reservas/{id}` (`POST`, `GET`; el listado admite `?recursoId=`) |
| Cancelar y reprogramar | `POST /negocios/{negocioId}/reservas/{id}/cancelar` y `.../reprogramar` |
| Registro de usuarios | `POST /auth/registro` |
| Inicio de sesión, renovación y cierre | `POST /auth/login`, `/auth/refresh`, `/auth/logout` |

Cada una admite crear (`POST`, responde 201 con `Location`), listar y obtener (`GET`), actualizar (`PUT`) y eliminar (`DELETE`, responde 204). Los errores usan 400 si los datos no son válidos, 404 si no existe y 409 si no se puede borrar porque tiene reservas asociadas o, en los horarios, si el turno se solapa con otro del mismo día.

La disponibilidad devuelve los turnos libres de un recurso para un servicio en una fecha. La fecha se interpreta en la zona horaria del negocio y los turnos salen en UTC; empiezan cada 15 minutos desde la apertura de cada tramo del horario, no se solapan con reservas confirmadas ni empiezan en el pasado, y solo se consulta hasta 60 días hacia adelante. Es una consulta informativa: no reserva nada, la garantía contra dobles reservas se aplica al crear la reserva.

Para reservar envío el servicio, el recurso y el instante de inicio, que debe ser uno de los turnos que ofrece la disponibilidad: si no lo es (pasado, fuera del horario o fuera de la rejilla de 15 minutos) responde 400, y si el turno ya está ocupado o el recurso o el servicio están inactivos responde 409. El fin se calcula con la duración del servicio y el precio se copia del servicio al reservar.

Se puede cancelar o reprogramar una reserva hasta 2 horas antes de que empiece (con exactamente 2 horas todavía se permite); si falta menos, o ya estaba cancelada, responde 409. Reprogramar acepta otro recurso y aplica las mismas reglas que reservar sin contar la propia reserva como ocupada.

Para registrarse envío email, contraseña (mínimo 8 caracteres y máximo 72 bytes en UTF-8) y nombre; la cuenta es de CLIENTE salvo que pida `"tipoDeCuenta": "NEGOCIO"`, y no se puede elegir ADMIN. La contraseña se guarda con BCrypt (hash con sal) y no se devuelve nunca; el email se guarda en minúsculas y es único sin distinguir mayúsculas (409 si ya existe).

Para iniciar sesión envío email y contraseña a `POST /auth/login` y recibo `{"accessToken": "...", "tipo": "Bearer", "expiraEn": 900, "refreshToken": "..."}`. El access token es un JWT firmado con HS256 que dura 15 minutos (`JWT_EXPIRACION_MINUTOS`) y lleva el id del usuario y su rol. Se envía en la cabecera `Authorization: Bearer <token>`; en Swagger se pega con el botón «Authorize». Si el email no existe o la contraseña es incorrecta, la respuesta es la misma (401 «Credenciales incorrectas»), y en ambos casos se ejecuta BCrypt para que el tiempo de respuesta tampoco delate qué cuentas existen.

El refresh token dura 7 días (`REFRESH_EXPIRACION_DIAS`) y sirve para una sola vez: `POST /auth/refresh` con `{"refreshToken": "..."}` devuelve un access token y un refresh token nuevos. Si llega uno que ya se había usado, revoco toda esa sesión, porque alguien tiene una copia; por eso un cliente no debe lanzar dos renovaciones a la vez con el mismo token. `POST /auth/logout` revoca la sesión (204). El access token ya emitido sigue valiendo hasta que caduque.

### Permisos

| Operación | Quién |
|---|---|
| Registro, login, renovación y cierre de sesión; health check y Swagger | Cualquiera |
| Consultar negocios, servicios, recursos, horarios y disponibilidad (`GET`) | Cualquiera |
| Crear un negocio (quien lo crea queda como propietario) | `NEGOCIO`, `ADMIN` |
| Editar y eliminar un negocio, y gestionar sus servicios, recursos y horarios | Su propietario o `ADMIN` |
| Listar las reservas de un negocio | Su propietario o `ADMIN` |
| Reservar (la reserva queda a nombre de quien la hace) | Cualquier usuario autenticado |
| Ver, cancelar y reprogramar una reserva | El cliente que la hizo, el propietario del negocio o `ADMIN` |
| Cualquier otra ruta | Cualquier usuario autenticado |

Sin token válido la respuesta es 401 (con `WWW-Authenticate: Bearer`) y con un rol insuficiente, 403. Con el rol correcto pero sobre un negocio o una reserva ajenos la respuesta es **404**, la misma que si no existieran, para no confirmar qué ids pertenecen a otros.

El registro público no permite crear administradores. Para el primero defino `ADMIN_EMAIL` y `ADMIN_PASSWORD` en el `.env`: se crea al arrancar si todavía no existe ninguno.

Limito las peticiones con contadores compartidos en Redis. Por dirección IP: 10 por minuto entre login y registro (`LIMITE_CREDENCIALES_POR_MINUTO`), 30 para renovar la sesión (`LIMITE_RENOVACION_POR_MINUTO`) y 120 para el resto de la API (`LIMITE_GENERAL_POR_MINUTO`). Los tres cupos son independientes; el health check queda fuera. Además, el login admite 5 intentos por minuto por cada par (email, IP) (`LIMITE_LOGIN_IDENTIDAD_POR_MINUTO`) y la renovación 10 por sesión (`LIMITE_RENOVACION_IDENTIDAD_POR_MINUTO`); el par evita que alguien gaste el cupo de otra persona. Si Redis no responde, cada instancia cuenta por su lado en memoria. Al superar el límite la respuesta es 429 con la cabecera `Retry-After` en segundos.

Los errores se devuelven en formato Problem Details (RFC 9457) con `Content-Type: application/problem+json`:

```json
{
  "title": "Datos inválidos",
  "status": 400,
  "detail": "Uno o más campos de la solicitud no son válidos.",
  "instance": "/negocios",
  "errores": [{"campo": "nombre", "mensaje": "must not be blank"}]
}
```

El `detail` explica la causa (por ejemplo «El turno ya está ocupado por otra reserva»). Los errores inesperados responden 500 con un mensaje genérico, sin detalles internos.

## Pruebas

```
cd backend
./mvnw test
```

Las pruebas necesitan Docker en marcha: Testcontainers levanta un PostgreSQL y un Redis temporales y los destruye al terminar.

El mismo comando corre en GitHub Actions en cada pull request y en cada push a `main` (`.github/workflows/ci.yml`).

## Decisiones técnicas

- **Aislamiento por negocio desde la ruta:** servicios y recursos cuelgan de `/negocios/{negocioId}/...` y toda consulta busca por `(id, negocioId)`. Si pides un recurso con el negocio equivocado, responde 404 como si no existiera. Hay pruebas que lo verifican.
- **Seguridad:** el modelo de amenazas, el porqué de JWT con refresh token rotado, las alternativas que descarté y la estrategia multi-tenant están en [docs/seguridad.md](docs/seguridad.md).
- **Aislamiento por propietario:** el rol decide qué tipo de operaciones puede hacer alguien y la propiedad, sobre cuáles. La gestión de un negocio se comprueba en un solo componente (`AccesoANegocios`), y en las reservas el acceso se verifica antes que el estado, para que un 409 no delate una reserva ajena. Lo pruebo con dos dueños y dos clientes.
- **Dueño y cliente obligatorios:** todo negocio tiene propietario y toda reserva tiene cliente (`NOT NULL`). La migración que lo impuso asigna los datos anteriores a una cuenta heredada, que solo se crea si hacen falta y no permite iniciar sesión; esos datos solo los puede gestionar un `ADMIN`.
- **El esquema lo maneja Flyway, no Hibernate:** uso `ddl-auto=validate`, así Hibernate solo comprueba que las entidades coincidan con las migraciones.
- **Claves foráneas compuestas:** una reserva referencia `(servicio_id, negocio_id)` y `(recurso_id, negocio_id)`, de modo que la base de datos impide mezclar datos de negocios distintos.
- **Cero dobles reservas:** una restricción de exclusión de PostgreSQL (`EXCLUDE USING gist` sobre el recurso y el rango `[inicio, fin)` de las reservas confirmadas) impide que dos reservas del mismo recurso se solapen, incluso si llegan a la vez o si el código tiene un fallo. Además bloqueo la fila del recurso al reservar para que las peticiones concurrentes hagan cola: solo con la restricción, una ráfaga sobre el mismo turno provocaba deadlocks que agotaban el pool de conexiones. Lo verifico con una prueba de 50 hilos sobre el mismo turno. Las mediciones, las alternativas y las limitaciones están en [docs/concurrencia.md](docs/concurrencia.md).
- **JWT con HS256 y sin estado:** firmo los tokens con una clave simétrica que viene de una variable de entorno (la API no arranca si tiene menos de 32 bytes), porque una sola API firma y verifica; con varios servicios verificando usaría RS256. El precio de no guardar nada en el servidor es que un access token no se puede revocar antes de caducar, por eso dura poco.
- **Refresh tokens opacos, hasheados y rotados:** son 256 bits aleatorios y en la base solo guardo su SHA-256 (con esa entropía no hace falta un hash lento, y necesito buscar por él). Bloqueo la fila del usuario al renovar para que dos peticiones simultáneas con el mismo token no obtengan dos sesiones; lo verifico con 10 hilos.
- **Rate limiting con token bucket en Redis:** elegí token bucket porque tolera una ráfaga corta sin permitir un ritmo sostenido por encima del límite, algo que una ventana fija no garantiza en sus bordes, y lo llevé a Redis con un script Lua atómico para que las instancias compartan los contadores. El login se limita por (email, IP) y no solo por email, para que nadie pueda bloquear la cuenta de otra persona. Tiene límites conocidos: un ataque repartido entre muchas IP solo lo frena el cupo de cada una, quienes comparten una IP pública (la wifi de un local) comparten cupo, y detrás de un proxy habrá que configurar qué cabecera de IP es de fiar. Con Redis caído vuelve a contar por instancia.
- **Identificador por petición en el MDC:** un filtro, el primero de la cadena, asigna un id a cada petición y lo deja en el MDC de Logback; así lo llevan todas las líneas de log y los errores, incluidos los 401 y 429 que salen de los filtros. Acepto el `X-Request-Id` del cliente solo con una lista corta de caracteres y 64 de largo, porque ese valor acaba en el log y uno con saltos de línea permitiría falsear entradas. Lo limpio al terminar porque los hilos del servidor se reutilizan.
- **Organización por funcionalidad:** el código está en paquetes `negocio/`, `servicio/` y `recurso/`, no separado por capas técnicas.
- **DTO como `record`:** los objetos de entrada y salida son inmutables y las entidades JPA quedan fuera de la API.

## Roadmap

| Etapa | Versión | Estado |
|---|---|---|
| 1. Base | v0.1.0 | ✅ Completada |
| 2. Reservas | v0.2.0 | ✅ Completada |
| 3. Usuarios y seguridad | v0.3.0 | ✅ Completada |
| 4. Asincronía | v0.4.0 | ✅ Completada |
| 5. Calidad y documentación | v0.5.0 | ⬜ Pendiente |
| 6. Observabilidad y despliegue | v0.6.0 | ⬜ Pendiente |
| 7. Frontend del cliente | v0.7.0 | ⬜ Pendiente |
| 8. Paneles de negocio y admin | v0.8.0 | ⬜ Pendiente |
| 9. Tiempo real y pulido | v1.0.0 | ⬜ Pendiente |
| 10. Kubernetes | v1.1.0 | ⬜ Pendiente |

## Licencia

MIT. Ver [LICENSE](LICENSE).
