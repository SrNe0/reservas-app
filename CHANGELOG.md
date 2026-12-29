# Changelog

Todos los cambios relevantes de este proyecto se documentan aquí. El formato sigue [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y el proyecto usa [versionado semántico](https://semver.org/lang/es/).

## [0.4.0] - 2026-12-29

Cuarta etapa: asincronía con Redis.

### Agregado
- Redis y Mailpit en Docker Compose y en las pruebas de integración (Testcontainers). Redis es una dependencia degradable: si se cae, la API sigue saludable y reservando.
- Recordatorio por correo 24 horas antes de cada reserva, enviado fuera de la petición por un trabajador que lee una cola en Redis (sorted set con arrendamiento). Entrega al menos una vez, y una recuperación periódica que reconstruye la cola desde PostgreSQL si se pierde.
- Caché de la consulta de disponibilidad en Redis (hash por negocio, recurso y fecha, TTL de 2 minutos) con invalidación al crear, cancelar o reprogramar una reserva. Reservar nunca se apoya en la caché.
- Límite de peticiones compartido entre instancias: token bucket en Redis con un script Lua atómico, y respaldo en memoria con pausa si Redis no responde.
- Límite por identidad: el login se limita por par (email, IP) y la renovación por sesión, además del cupo por IP, con 429 y `Retry-After`.
- Documentos `docs/recordatorios.md` y `docs/cache-disponibilidad.md` con las decisiones, las garantías, las alternativas descartadas y las limitaciones conocidas.
- Pruebas: de 273 a 338.

### Cambios
- Los cupos por IP pasan de la memoria de cada instancia a Redis. Variables nuevas en `.env.example`: `RECORDATORIOS_ACTIVOS`, `LIMITE_LOGIN_IDENTIDAD_POR_MINUTO` y `LIMITE_RENOVACION_IDENTIDAD_POR_MINUTO`.
- Migración `V8` (`recordatorio_enviado_en` en `reserva`).

### Pendiente para próximas versiones
- La caché no se invalida al cambiar horarios, servicios o recursos; esos cambios solo se ven al caducar el TTL. Idea: versionar la clave por negocio.
- Protección contra *cache stampede* y cierre de la carrera entre leer e invalidar.
- Recordatorios: arrendamiento fijo de 5 minutos y recuperación que recorre todas las reservas pendientes.
- Límite de peticiones detrás de un proxy (cabecera de IP de confianza) y ataques repartidos entre muchas IP.
- Redis con `maxmemory` y políticas separadas para caché y cola.

## [0.3.0] - 2026-12-04

Tercera etapa: usuarios y seguridad.

### Agregado
- Registro (`POST /auth/registro`) con contraseñas guardadas con BCrypt.
- Inicio de sesión con access token JWT (HS256, 15 minutos) y refresh token opaco de 7 días, rotado en cada uso y con revocación de toda la sesión si se reutiliza. Renovación y cierre de sesión en `/auth/refresh` y `/auth/logout`.
- Roles `ADMIN`, `NEGOCIO` y `CLIENTE` con autorización por endpoint, cerrada por defecto. Primer administrador opcional desde `ADMIN_EMAIL` y `ADMIN_PASSWORD`.
- Aislamiento multi-tenant: cada negocio lo gestiona su propietario y cada reserva la ven y modifican su cliente, el propietario del negocio o un administrador. Lo ajeno responde 404.
- Límite de peticiones por IP con token bucket y tres cupos independientes (login y registro, renovación de sesión y resto de la API), con 429 y `Retry-After`.
- Errores en formato Problem Details (RFC 9457).
- Documento `docs/seguridad.md` con el modelo de amenazas, las decisiones, las alternativas descartadas y las limitaciones conocidas.
- Pruebas: de 93 a 273, entre ellas las de aislamiento entre dueños y entre clientes.

### Cambios
- Las operaciones de gestión y las reservas exigen ahora autenticación (`Authorization: Bearer`).
- `JWT_SECRET` es obligatoria (mínimo 32 bytes). Variables nuevas en `.env.example`.
- Migración `V6` (`refresh_token`) y `V7`: `propietario_id` y `cliente_id` pasan a ser obligatorios. Los datos anteriores se asignan a una cuenta heredada que no permite iniciar sesión.

### Corregido
- El registro respondía 500 con contraseñas de más de 72 bytes en UTF-8, y el login ignoraba lo que pasara de ese byte.

### Pendiente para próximas versiones
- Revocación inmediata de access tokens, purga y vida máxima de las sesiones, y rotación de `JWT_SECRET` sin cortes.
- Límite de peticiones compartido entre instancias, por identidad y preparado para un proxy.
- Confirmación del registro por correo para no revelar qué cuentas existen.
- Recordatorios asíncronos y caché de disponibilidad (Etapa 4).

## [0.2.0] - 2026-11-03

Segunda etapa: reservas, con cero dobles reservas bajo concurrencia.

### Agregado
- CRUD de horarios de atención (`/negocios/{negocioId}/horarios`), con turnos partidos el mismo día y validación de solapes.
- Disponibilidad por recurso: `GET /negocios/{negocioId}/recursos/{recursoId}/disponibilidad`. Calcula los turnos libres en la zona horaria del negocio, en rejilla de 15 minutos, sin solaparse con reservas confirmadas ni empezar en el pasado, y maneja el cambio de hora.
- Reservas: crear, obtener y listar (`/negocios/{negocioId}/reservas`). El inicio debe ser un turno que ofrece la disponibilidad: 400 si no lo es, 409 si está ocupado o el recurso o el servicio están inactivos.
- Prevención de dobles reservas: restricción de exclusión de PostgreSQL (`EXCLUDE USING gist`) sobre las reservas confirmadas de un recurso, más bloqueo de la fila del recurso al reservar. Una prueba de 50 hilos al mismo turno deja una sola reserva y 49 respuestas 409.
- Cancelar y reprogramar reservas (`.../cancelar` y `.../reprogramar`) con un mínimo de 2 horas de antelación, reprogramación a otro recurso y bloqueos en orden fijo.
- Documento `docs/concurrencia.md` con las mediciones, las alternativas consideradas y las limitaciones.
- Pruebas: de 34 a 93, entre ellas las de concurrencia con hilos reales (crear y reprogramar).

### Cambios
- Migración `V5` con la extensión `btree_gist` y la restricción `ex_reserva_recurso_solape`.

### Pendiente para próximas versiones
- Usuarios, JWT y roles; los campos `propietario_id` y `cliente_id` pasarán a ser obligatorios (Etapa 3).
- Mensajes de error unificados con RFC 7807: hoy las respuestas de error no incluyen el mensaje (Etapa 3).
- Recordatorios asíncronos y caché de disponibilidad (Etapa 4).
- Días u horas bloqueados, paginación y filtros (Etapas 5 y 8).

## [0.1.0] - 2026-10-26

Primera etapa: la base del proyecto.

### Agregado
- Estructura del monorepo (`backend/`, `frontend/`, `infra/`, `docs/`), licencia MIT y README inicial.
- API con Spring Boot 4 y Java 21, con health check en `/actuator/health`.
- Docker Compose con la API y PostgreSQL 17, healthchecks y variables en `.env.example`.
- Esquema de base de datos con Flyway: usuarios, negocios, servicios, recursos, horarios y reservas, con claves foráneas compuestas que impiden mezclar datos de negocios distintos.
- CRUD de negocios (`/negocios`), servicios y recursos (`/negocios/{negocioId}/servicios` y `/recursos`), con validación, respuestas 201/204/400/404/409 y documentación en Swagger UI.
- Aislamiento por negocio: un servicio o recurso de otro negocio responde 404.
- 34 pruebas de integración con Testcontainers (PostgreSQL real).
- CI con GitHub Actions: compila y corre las pruebas en cada pull request y en cada push a `main`.
- Protección de `main`: solo se fusiona por pull request con el CI en verde.

### Pendiente para próximas versiones
- Cálculo de horarios disponibles y creación de reservas con prevención de dobles reservas (Etapa 2).
- Usuarios, JWT y roles; los campos `propietario_id` y `cliente_id` pasarán a ser obligatorios (Etapa 3).
- Mensajes de error unificados con RFC 7807 (Etapa 3).

[0.4.0]: https://github.com/SrNe0/reservas-app/releases/tag/v0.4.0
[0.3.0]: https://github.com/SrNe0/reservas-app/releases/tag/v0.3.0
[0.2.0]: https://github.com/SrNe0/reservas-app/releases/tag/v0.2.0
[0.1.0]: https://github.com/SrNe0/reservas-app/releases/tag/v0.1.0
