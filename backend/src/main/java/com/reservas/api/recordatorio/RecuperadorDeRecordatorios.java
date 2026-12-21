package com.reservas.api.recordatorio;

import com.reservas.api.reserva.EstadoReserva;
import com.reservas.api.reserva.Reserva;
import com.reservas.api.reserva.ReservaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * Red de seguridad para el aviso que no llegó a la cola: Redis caído al reservar, cola vaciada o
 * reinicio sin persistencia. La base de datos es la fuente de verdad; esto la compara con Redis.
 */
@Component
public class RecuperadorDeRecordatorios {

    private static final Logger log = LoggerFactory.getLogger(RecuperadorDeRecordatorios.class);

    // Quien reservó con menos de 24 h de margen no recibe aviso. Se admite una hora de retraso para
    // recuperar uno atrasado, pero nunca para uno que por regla no se programó.
    static final Duration TOLERANCIA = Duration.ofHours(1);

    private final ReservaRepository reservas;
    private final ColaDeRecordatorios cola;
    private final Clock reloj;

    public RecuperadorDeRecordatorios(ReservaRepository reservas, ColaDeRecordatorios cola, Clock reloj) {
        this.reservas = reservas;
        this.cola = cola;
        this.reloj = reloj;
    }

    @Scheduled(fixedDelayString = "${app.recordatorios.recuperacion}")
    public void reencolarPerdidos() {
        try {
            var desde = reloj.instant().plus(EnvioDeRecordatorios.ANTELACION).minus(TOLERANCIA);
            int reencolados = 0;
            for (Reserva reserva : reservas
                    .findByEstadoAndRecordatorioEnviadoEnIsNullAndInicioAfter(EstadoReserva.CONFIRMADA, desde)) {
                if (cola.reencolarSiFalta(reserva.getId(), reserva.getInicio())) {
                    reencolados++;
                }
            }
            if (reencolados > 0) {
                log.info("Se reencolaron {} recordatorios que faltaban en Redis", reencolados);
            }
        } catch (RuntimeException e) {
            log.warn("No se pudo revisar la cola de recordatorios", e);
        }
    }

}
