package com.reservas.api.recordatorio;

import com.reservas.api.reserva.ReservaCancelada;
import com.reservas.api.reserva.ReservaProgramada;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Traduce lo que pasa con una reserva a la cola. Por defecto @TransactionalEventListener actúa después
 * del commit: si la reserva se deshace, nunca se llega a encolar nada.
 */
@Component
class ProgramadorDeRecordatorios {

    private static final Logger log = LoggerFactory.getLogger(ProgramadorDeRecordatorios.class);

    private final ColaDeRecordatorios cola;

    ProgramadorDeRecordatorios(ColaDeRecordatorios cola) {
        this.cola = cola;
    }

    @TransactionalEventListener
    void alProgramarse(ReservaProgramada evento) {
        try {
            cola.programar(evento.reservaId(), evento.inicio());
        } catch (RuntimeException e) {
            // La reserva ya está confirmada: que Redis falle no debe romper la respuesta. La tarea de
            // recuperación volverá a encolar lo que quedó sin programar.
            log.warn("No se pudo programar el recordatorio de la reserva {}", evento.reservaId(), e);
        }
    }

    @TransactionalEventListener
    void alCancelarse(ReservaCancelada evento) {
        try {
            cola.quitar(evento.reservaId());
        } catch (RuntimeException e) {
            // Si el aviso queda en la cola, el envío comprueba en la base que la reserva siga confirmada
            log.warn("No se pudo retirar el recordatorio de la reserva {}", evento.reservaId(), e);
        }
    }

}
