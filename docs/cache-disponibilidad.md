# Caché de disponibilidad

La consulta de turnos libres (`GET /negocios/{id}/recursos/{id}/disponibilidad`) es la más repetida de la API: cada cliente que abre la pantalla de reserva la pide, y casi siempre recibe lo mismo que el anterior. La guardo en Redis durante un máximo de 2 minutos y la borro cuando una reserva cambia lo que muestra. Aquí explico cómo funciona, qué decisiones tomé y dónde se queda corta.

## Flujo

1. `DisponibilidadService.disponibilidad` busca la respuesta en Redis. Si está, la devuelve sin abrir transacción ni tocar PostgreSQL.
2. Si no está, la calcula contra la base (horarios − reservas) y la guarda en Redis. Es el patrón **cache-aside**: la aplicación decide cuándo leer y cuándo llenar la caché, y Redis no sabe nada de la base.
3. Al crear, cancelar o reprogramar una reserva, `ReservaService` publica un evento `DisponibilidadCambiada` con el negocio, el recurso y el día afectado. Una reprogramación publica dos: el hueco que se libera y el que se ocupa.
4. `InvalidadorDeDisponibilidad` atiende el evento **después del commit** y borra la clave.

## Cómo guardo los datos

La clave es `disponibilidad:{negocio}:{recurso}:{fecha}` y es un **hash** de Redis: cada servicio es un campo, y su valor, la respuesta en JSON.

Lo hice así porque una reserva cambia los turnos de *todos* los servicios de ese recurso y día (un corte de 30 min y un tinte de 2 h compiten por el mismo hueco). Con un hash, un único `DEL` los invalida a todos sin recorrer claves ni mantener un índice.

El TTL (2 minutos, propiedad `app.cache.disponibilidad-ttl`) se fija con un script Lua: `HSET` y después `EXPIRE ... NX`. El `NX` solo asigna el plazo si la clave no tenía uno, es decir, al crearla. Así un campo escrito más tarde vive menos que 2 minutos, nunca más, y ninguna respuesta puede envejecer más que el TTL aunque otros servicios sigan escribiendo en el mismo hash. Sin `NX`, cada escritura renovaría el plazo y una clave muy consultada podría no caducar jamás.

## Decisiones

| Decisión | Por qué |
|---|---|
| La validación de una reserva nunca usa la caché | Reservar llama a `turnos`, que calcula siempre contra PostgreSQL y se apoya en el bloqueo y la restricción de exclusión (ver [concurrencia.md](concurrencia.md)). La caché es informativa: si mostrara un turno ya ocupado, el peor caso es un 409 al intentar reservarlo. |
| Invalidar después del commit | Si borrara antes, otra consulta podría recalcular con datos aún sin confirmar y volver a llenar la caché con el estado viejo. Con `AFTER_COMMIT` la base ya tiene el cambio cuando se borra la clave. |
| Un `DEL` y no actualizar la caché | Reescribir la respuesta desde el evento obligaría a duplicar el cálculo de turnos. Borrar es más simple y el siguiente lector la recalcula. |
| TTL corto de 2 minutos | Es la red de seguridad de todo lo que la invalidación no cubre (ver limitaciones). Un dato viejo vive 2 minutos como máximo. |
| La fecha se toma en la zona horaria del negocio | El día de una reserva depende de la zona del negocio, no de la del servidor. |
| Programática y no `@Transactional` | Un acierto de caché no debe abrir transacción ni coger una conexión del pool. |
| Redis es degradable | Si falla al leer, al guardar o al invalidar, la consulta se calcula contra la base y se registra un aviso. La caché nunca hace caer la API. |

## Doble escritura: PostgreSQL y Redis

Una reserva toca dos sistemas, PostgreSQL y Redis, y no existe una transacción que cubra los dos. Puede fallar cualquiera de los pasos, y con tres posibles órdenes de escritura el resultado cambia:

| Orden | Qué puede salir mal |
|---|---|
| Redis y luego la base | Si la base deshace la transacción, Redis quedó cambiado por una reserva que no existe. |
| Base y Redis en la misma petición | Si Redis falla tras el commit, la reserva existe pero Redis tiene datos viejos, y la petición devuelve un error aunque la reserva se hizo. |
| **Base, commit, y después Redis** (lo que hago) | Si Redis falla, la reserva sigue confirmada y el dato viejo solo dura hasta que caduque el TTL. |

Elegí el tercero con una regla: **la base de datos es la fuente de verdad y Redis solo guarda copias que se pueden reconstruir**. Un fallo de Redis puede retrasar que una copia se actualice, pero nunca cambiar lo que se confirmó. Es la misma regla de los recordatorios (ver [recordatorios.md](recordatorios.md)): allí la cola de Redis se encola tras el commit y un recuperador la reconstruye desde la base si se pierde; aquí lo que repara una invalidación fallida es el TTL.

## Alternativas descartadas

- **Cachear con `@Cacheable` de Spring:** la anotación es cómoda para pares simples clave-valor, pero no expresa de forma directa un hash por `(negocio, recurso, fecha)` con un campo por servicio ni un TTL fijado solo al crear la clave (`EXPIRE ... NX` en Lua). Además, si se combina con `@Transactional` en la misma clase hay que vigilar el orden de los proxies para no abrir transacción en un acierto, y degradar ante caídas de Redis exige configurar aparte un `CacheErrorHandler`. Con `StringRedisTemplate` y `CacheDeDisponibilidad` cada regla queda explícita y fácil de probar.
- **Una clave por `(negocio, recurso, fecha, servicio)` en lugar de un hash:** cada respuesta tendría su propio `GET`/`SET` y TTL independiente, pero al reservar un turno habría que invalidar todos los servicios de ese recurso y día. Eso obligaría a consultar los servicios activos en PostgreSQL para lanzar varios `DEL`, mantener un índice auxiliar en Redis o recorrer claves con `SCAN` (costoso y no atómico). El hash reduce toda la invalidación a un solo `DEL`.
- **Actualizar la caché al escribir (*write-through*) en lugar de borrarla:** recalcular y reescribir en Redis todos los servicios afectados desde el evento de reserva duplicaría trabajo en la ruta de escritura y consumiría consultas a PostgreSQL incluso para servicios o días que nadie vuelve a pedir. Invalidar con `DEL` mantiene el flujo simple y solo recalcula bajo demanda.
- **No cachear y optimizar solo SQL e índices:** `DisponibilidadService.consultar` ya acota las reservas confirmadas por recurso y ventana del día, pero sin caché cada petición igualmente ocupa una conexión del pool, consulta negocio, recurso, servicio, horarios y reservas, y ejecuta `CalculadoraDeTurnos`. Optimizar SQL mejora los fallos de caché, pero no evita repetir ese trabajo cuando muchos clientes consultan el mismo día.
- **Invalidar antes del commit de la transacción:** bajo `READ COMMITTED`, una consulta concurrente que llegue entre el `DEL` y el commit leería el estado antiguo y volvería a guardar la respuesta vieja en Redis, y un rollback habría invalidado la caché sin motivo.

## Limitaciones conocidas

- **Carrera entre lectura (fallo de caché) e invalidación:** si una petición A falla en Redis y lee de PostgreSQL justo antes de que una petición B confirme una reserva y ejecute `DEL`, la petición A puede terminar ejecutando `cache.guardar` *después* del `DEL` y dejar en Redis la lista vieja con un turno ya ocupado. Se ve bajo concurrencia entre consultas y reservas sobre el mismo día. El daño queda acotado a un máximo de 2 minutos por `EXPIRE ... NX`, y si alguien intenta reservar ese turno `ReservaService` lo rechaza con 409 contra PostgreSQL; acepto esta ventana porque la disponibilidad es informativa. Si hiciera falta cerrarla, se podría guardar una marca de última invalidación en Redis y comprobarla dentro del script Lua antes de escribir.
- **Cambios de horarios, servicios, recursos o zona horaria no invalidan la caché:** ni `HorarioService`, ni `ServicioService`, ni `RecursoService` ni `NegocioService` publican `DisponibilidadCambiada`. Si un dueño recorta el horario, cambia la duración de un servicio, desactiva un recurso o cambia la zona horaria, la consulta puede seguir devolviendo la disponibilidad anterior hasta que caduque el TTL de 2 minutos (aunque intentar reservar un turno ya inválido falla con 400 o 409 porque `ReservaService` valida contra la base). Como estos cambios son poco frecuentes, acepto los 2 minutos de margen; para invalidarlos al instante sin escanear claves, versionaría la clave por negocio (`disponibilidad:{negocio}:v{version}:{recurso}:{fecha}`) incrementando la versión con `INCR` en cada cambio de configuración —sin TTL en la clave de versión, o con uno mayor que el de la caché, y preferiblemente usando un timestamp para no retroceder de versión y resucitar claves aún vigentes si Redis la pierde—, a costa de una lectura extra a Redis por consulta.
- **Reservas que cruzan la medianoche:** `ReservaService` publica `DisponibilidadCambiada` usando únicamente la fecha local de `inicio`. Hoy `HorarioService` exige que `horaCierre` sea posterior a `horaApertura` dentro del mismo día y `CalculadoraDeTurnos` no genera turnos más allá de `horario.fin()`, así que una reserva normal no cruza las 00:00. Sin embargo, si en el futuro admito horarios nocturnos que atraviesen la medianoche (por ejemplo, 22:00–02:00), la invalidación solo limpiaría el día de inicio y dejaría el día siguiente desactualizado hasta el TTL; habría que publicar un evento por cada fecha local tocada por `[inicio, fin)`.
- **Sin protección contra *cache stampede*:** cuando expira el TTL de un día muy consultado (o justo tras un `DEL` por una reserva), todas las peticiones concurrentes ven un fallo a la vez y ejecutan `calcular` en paralelo contra PostgreSQL, repitiendo el mismo cálculo y escribiendo lo mismo en Redis. Para el volumen actual es asumible y no quiero introducir bloqueos en la ruta de lectura; bajo tráfico alto mitigaría esto agrupando consultas en vuelo (*single-flight* por instancia o un bloqueo breve en Redis) o refrescando la clave de forma probabilística antes de que venza el TTL, a cambio de mayor complejidad operativa.
- **Instancia de Redis compartida con la cola de recordatorios y el límite de peticiones:** la caché vive en el mismo Redis con AOF y sin `maxmemory` (la política por defecto es `noeviction`, la adecuada para no expulsar recordatorios). Así, la caché depende por completo de que todas sus claves lleven TTL y de fijar `maxmemory` en producción; si la caché creciera mucho bajo carga, podría presionar la memoria del contenedor y afectar a la cola. Separar una instancia (o al menos aislar políticas de expulsión tipo `allkeys-lru` solo para caché) resolvería esto cuando el volumen lo justifique.
