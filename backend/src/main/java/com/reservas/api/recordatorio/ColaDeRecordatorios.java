package com.reservas.api.recordatorio;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Cola de recordatorios en un sorted set de Redis: el miembro es el id de la reserva y el score, el
 * instante de envío en milisegundos. Redis guarda los scores como double, que representa sin pérdida
 * enteros de hasta 2^53; los milisegundos actuales (~1,8e12) caben de sobra.
 */
@Component
public class ColaDeRecordatorios {

    static final String CLAVE = "recordatorios";

    // Atómico en Redis: lee las tareas vencidas y corre su score antes de devolverlas
    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> SCRIPT_TOMAR_VENCIDAS = new DefaultRedisScript<>("""
            local vencidas = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, ARGV[2])
            for i = 1, #vencidas do
                redis.call('ZADD', KEYS[1], ARGV[3], vencidas[i])
            end
            return vencidas
            """, List.class);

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

    /**
     * Toma hasta {@code maximo} tareas vencidas (las más antiguas primero) y las arrienda moviendo su
     * score a {@code ahora + arrendamiento}. El script Lua garantiza que dos trabajadores no puedan
     * tomar la misma tarea a la vez.
     */
    public List<Long> tomarVencidas(Instant ahora, int maximo, Duration arrendamiento) {
        if (maximo < 1) {
            return List.of();
        }
        if (!arrendamiento.isPositive()) {
            throw new IllegalArgumentException("El arrendamiento debe ser positivo");
        }
        List<?> resultado = redis.execute(
                SCRIPT_TOMAR_VENCIDAS,
                List.of(CLAVE),
                String.valueOf(ahora.toEpochMilli()),
                String.valueOf(maximo),
                String.valueOf(ahora.plus(arrendamiento).toEpochMilli()));
        if (resultado == null || resultado.isEmpty()) {
            return List.of();
        }
        return resultado.stream()
                .map(elemento -> Long.valueOf(elemento.toString()))
                .toList();
    }

    /**
     * Para la recuperación: programa el aviso solo si la tarea no está en la cola (ZADD NX), de modo que
     * no se pisen ni las tareas arrendadas ni las reprogramadas. A diferencia de {@link #programar}, no
     * descarta una hora ya pasada: un aviso atrasado se envía pronto.
     */
    boolean reencolarSiFalta(Long reservaId, Instant inicio) {
        Instant enviarEn = inicio.minus(EnvioDeRecordatorios.ANTELACION);
        return Boolean.TRUE.equals(
                redis.opsForZSet().addIfAbsent(CLAVE, reservaId.toString(), enviarEn.toEpochMilli()));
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
