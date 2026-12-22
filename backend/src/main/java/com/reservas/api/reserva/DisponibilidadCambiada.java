package com.reservas.api.reserva;

import java.time.LocalDate;

/** Los turnos libres de un recurso en un día (según la zona horaria del negocio) pueden haber cambiado. */
public record DisponibilidadCambiada(Long negocioId, Long recursoId, LocalDate fecha) {
}
