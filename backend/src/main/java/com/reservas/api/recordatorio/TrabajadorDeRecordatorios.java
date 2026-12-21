package com.reservas.api.recordatorio;

import com.reservas.api.reserva.ReservaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * Saca de la cola los avisos que ya les toca y los envía, fuera de cualquier petición. Pueden correr
 * varios a la vez, en esta o en otra instancia: el arrendamiento de la cola evita que tomen lo mismo.
 */
@Component
public class TrabajadorDeRecordatorios {

    private static final Logger log = LoggerFactory.getLogger(TrabajadorDeRecordatorios.class);

    private final ColaDeRecordatorios cola;
    private final EnvioDeRecordatorios envio;
    private final ReservaRepository reservas;
    private final Clock reloj;
    private final int lote;
    private final Duration arrendamiento;

    public TrabajadorDeRecordatorios(ColaDeRecordatorios cola, EnvioDeRecordatorios envio,
                                     ReservaRepository reservas, Clock reloj,
                                     @Value("${app.recordatorios.lote}") int lote,
                                     @Value("${app.recordatorios.arrendamiento}") Duration arrendamiento) {
        this.cola = cola;
        this.envio = envio;
        this.reservas = reservas;
        this.reloj = reloj;
        this.lote = lote;
        this.arrendamiento = arrendamiento;
    }

    @Scheduled(fixedDelayString = "${app.recordatorios.intervalo}")
    public void procesarVencidas() {
        try {
            List<Long> tomadas;
            do {
                tomadas = cola.tomarVencidas(reloj.instant(), lote, arrendamiento);
                tomadas.forEach(this::procesar);
                // Un lote completo sugiere que queda más pendiente
            } while (tomadas.size() == lote);
        } catch (RuntimeException e) {
            // Redis caído: no hay nada que hacer hasta el próximo ciclo
            log.warn("No se pudo leer la cola de recordatorios", e);
        }
    }

    private void procesar(Long reservaId) {
        try {
            switch (envio.enviar(reservaId)) {
                case ENVIADO, NO_APLICA -> cola.quitar(reservaId);
                // La tarea quedó con una hora vieja (p. ej. se reprogramó): se recoloca donde toca
                case ANTICIPADO -> reservas.findById(reservaId)
                        .ifPresentOrElse(r -> cola.programar(r.getId(), r.getInicio()),
                                () -> cola.quitar(reservaId));
            }
        } catch (RuntimeException e) {
            // Sin quitarla: sigue arrendada y reaparecerá sola cuando venza el arrendamiento
            log.warn("Falló el recordatorio de la reserva {}; se reintentará", reservaId, e);
        }
    }

}
