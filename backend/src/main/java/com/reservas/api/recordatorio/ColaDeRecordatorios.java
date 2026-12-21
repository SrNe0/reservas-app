package com.reservas.api.recordatorio;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

/**
 * Cola de recordatorios en un sorted set de Redis: el miembro es el id de la reserva y el score, el
 * instante de envío en milisegundos. Redis guarda los scores como double, que representa sin pérdida
 * enteros de hasta 2^53; los milisegundos actuales (~1,8e12) caben de sobra.
 */
@Component
public class ColaDeRecordatorios {

    static final String CLAVE = "recordatorios";

    private final StringRedisTemplate redis;
    private final Clock reloj;

    public ColaDeRecordatorios(StringRedisTemplate redis, Clock reloj) {
        this.redis = redis;
        this.reloj = reloj;
    }

    /**
     * Programa el aviso de una reserva a su hora (inicio menos la antelación). ZADD sobre un miembro que
     * ya existe solo cambia su score, así que sirve igual para crear y para reprogramar.
     */
    public void programar(Long reservaId, Instant inicio) {
        Instant enviarEn = inicio.minus(EnvioDeRecordatorios.ANTELACION);
        if (!enviarEn.isAfter(reloj.instant())) {
            // Quien reserva con menos de un día de margen no recibe aviso; y si la reserva ya tenía uno, se retira
            quitar(reservaId);
            return;
        }
        redis.opsForZSet().add(CLAVE, reservaId.toString(), enviarEn.toEpochMilli());
    }

    public void quitar(Long reservaId) {
        redis.opsForZSet().remove(CLAVE, reservaId.toString());
    }

    /** Solo lo usan las pruebas: cuándo está programado un aviso y cuántos hay. */
    Double puntaje(Long reservaId) {
        return redis.opsForZSet().score(CLAVE, reservaId.toString());
    }

    long tamano() {
        Long total = redis.opsForZSet().zCard(CLAVE);
        return total == null ? 0 : total;
    }

}
