# Recordatorios de reservas

Cada reserva confirmada recibe un correo 24 horas antes de su inicio. El envío no ocurre dentro de la petición que crea la reserva: lo hace un trabajador que lee una cola en Redis. Aquí explico cómo funciona, qué garantiza y qué pasa cuando algo falla.

## Flujo

1. Al crear o reprogramar una reserva, `ReservaService` publica un evento. Un listener transaccional lo atiende **después del commit** y hace `ZADD` en el sorted set `recordatorios`: el miembro es el id de la reserva y el score, el instante de envío en milisegundos (inicio menos 24 h).
2. Al cancelar, el mismo mecanismo hace `ZREM`.
3. Cada 30 segundos, `TrabajadorDeRecordatorios` toma las tareas vencidas con un script Lua, comprueba en PostgreSQL que el aviso siga teniendo sentido y envía el correo.
4. Si el correo sale, se marca `reserva.recordatorio_enviado_en` y la tarea se quita de la cola.
5. Cada 10 minutos, `RecuperadorDeRecordatorios` compara la base con la cola y reencola lo que falte.

## Decisiones

| Decisión | Por qué |
|---|---|
| Encolar solo tras el commit | Si encolara dentro de la transacción y esta se deshiciera, quedaría un aviso de una reserva que no existe. |
| Sorted set con el instante de envío como score | Una sola estructura da orden, consulta de lo vencido y reprogramar con un `ZADD`. |
| Tomar con un script Lua | Leer y luego escribir desde Java deja un hueco en el que dos trabajadores leen lo mismo. El script se ejecuta entero en Redis. |
| Arrendamiento en vez de borrar al tomar | Al tomar una tarea corro su score 5 minutos hacia adelante. Si el trabajador cae, reaparece sola. |
| Comprobar en la base antes de enviar | La cola puede tener datos viejos. La base decide: reserva confirmada, sin aviso previo, no empezada y ya dentro de la ventana de 24 h. |
| Menos de 24 h de margen: no hay aviso | Quien acaba de reservar no necesita un recordatorio inmediato. Si una reprogramación deja la reserva dentro de esa ventana, se retira el aviso anterior. |
| Redis es degradable | Si falla al encolar, la reserva sigue confirmada y la recuperación lo repara. |

## Qué garantiza

La entrega es **al menos una vez**. Prefiero un recordatorio repetido a uno perdido: un cliente que olvida su cita le cuesta dinero al negocio, y uno repetido es una molestia menor.

## Qué pasa si algo falla

| Fallo | Resultado |
|---|---|
| Un trabajador cae mientras envía | La tarea sigue arrendada; reaparece al vencer el arrendamiento y otro trabajador la envía. Si el correo ya había salido pero no se alcanzó a marcar, se repite. |
| El servidor de correo falla | La excepción no quita la tarea: queda arrendada y se reintenta al vencer el plazo. |
| Dos trabajadores a la vez | No toman la misma tarea; el script Lua es atómico. |
| La reserva se reprograma mientras su tarea está en vuelo | Si el aviso ya había salido, la marca se limpia al reprogramar y la recuperación reencola la nueva hora. |
| Redis caído al reservar | Se registra un aviso en el log y no se encola. La recuperación lo reencola cuando Redis vuelva. |
| Redis pierde la cola | Lo mismo: la recuperación reconstruye desde la base lo que falte. |

## Limitaciones conocidas

- El arrendamiento dura 5 minutos. Un lote que tarde más (10 correos con un SMTP muy lento) podría repetirse en otro trabajador.
- La recuperación recorre todas las reservas pendientes cada 10 minutos. Con muchas reservas habría que paginar o limitar la consulta por fecha.
- Las cuentas sin correo válido (la cuenta heredada de la migración V7) se reencolan en cada ciclo y se descartan al procesarse.
- Si la tarea de una reserva reprogramada se envía a la vez que se reprograma, el cliente podría recibir un aviso con la hora anterior.

El razonamiento sobre escribir en PostgreSQL y en Redis sin una transacción común, que aplica igual aquí, está en [cache-disponibilidad.md](cache-disponibilidad.md#doble-escritura-postgresql-y-redis).
