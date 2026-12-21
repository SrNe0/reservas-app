package com.reservas.api.reserva;

import java.time.Instant;

/** Una reserva quedó confirmada con este inicio: porque se creó o porque se reprogramó. */
public record ReservaProgramada(Long reservaId, Instant inicio) {
}
