package com.reservas.api.disponibilidad;

import com.reservas.api.reserva.DisponibilidadCambiada;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** Borra de la caché lo que una reserva dejó viejo, una vez confirmada la transacción. */
@Component
class InvalidadorDeDisponibilidad {

    private static final Logger log = LoggerFactory.getLogger(InvalidadorDeDisponibilidad.class);

    private final CacheDeDisponibilidad cache;

    InvalidadorDeDisponibilidad(CacheDeDisponibilidad cache) {
        this.cache = cache;
    }

    // Antes del commit se podría invalidar y que otra consulta volviera a llenar la caché con datos
    // todavía sin confirmar; por eso es después
    @TransactionalEventListener
    void alCambiar(DisponibilidadCambiada evento) {
        try {
            cache.invalidar(evento.negocioId(), evento.recursoId(), evento.fecha());
        } catch (RuntimeException e) {
            // Sin invalidar, la respuesta vieja vive como mucho hasta que caduque su TTL
            log.warn("No se pudo invalidar la caché de disponibilidad", e);
        }
    }

}
