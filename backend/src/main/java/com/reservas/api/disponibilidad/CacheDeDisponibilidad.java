package com.reservas.api.disponibilidad;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Caché de la consulta de disponibilidad. Cada (negocio, recurso, fecha) es un hash de Redis y cada
 * servicio, un campo del hash: una reserva cambia los turnos de todos los servicios de ese recurso y día,
 * y así se invalida todo con un solo DEL sin recorrer claves.
 *
 * El TTL se fija solo al crear el hash (EXPIRE ... NX): un campo escrito después vive menos, nunca más,
 * así que ninguna respuesta puede envejecer más que el TTL aunque se siga escribiendo en el hash.
 * Redis es opcional: si falla, se calcula siempre y la consulta sigue funcionando.
 */
@Component
public class CacheDeDisponibilidad {

    private static final Logger log = LoggerFactory.getLogger(CacheDeDisponibilidad.class);

    private static final DefaultRedisScript<Long> GUARDAR = new DefaultRedisScript<>("""
            redis.call('HSET', KEYS[1], ARGV[1], ARGV[2])
            redis.call('EXPIRE', KEYS[1], ARGV[3], 'NX')
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final Duration ttl;

    public CacheDeDisponibilidad(StringRedisTemplate redis, JsonMapper json,
                                 @Value("${app.cache.disponibilidad-ttl}") Duration ttl) {
        this.redis = redis;
        this.json = json;
        this.ttl = ttl;
    }

    Optional<DisponibilidadResponse> obtener(Long negocioId, Long recursoId, Long servicioId, LocalDate fecha) {
        try {
            Object valor = redis.opsForHash().get(clave(negocioId, recursoId, fecha), servicioId.toString());
            return valor == null
                    ? Optional.empty()
                    : Optional.of(json.readValue(valor.toString(), DisponibilidadResponse.class));
        } catch (RuntimeException e) {
            // Sin Redis o con un valor ilegible, se trata como si no estuviera en la caché
            log.warn("No se pudo leer la caché de disponibilidad", e);
            return Optional.empty();
        }
    }

    void guardar(Long negocioId, Long recursoId, Long servicioId, LocalDate fecha,
                 DisponibilidadResponse respuesta) {
        try {
            redis.execute(GUARDAR, List.of(clave(negocioId, recursoId, fecha)),
                    servicioId.toString(), json.writeValueAsString(respuesta),
                    String.valueOf(ttl.toSeconds()));
        } catch (RuntimeException e) {
            log.warn("No se pudo guardar en la caché de disponibilidad", e);
        }
    }

    /**
     * Borra de Redis el hash completo de (negocio, recurso, fecha): con un único DEL se invalidan las
     * respuestas cacheadas de todos los servicios de ese recurso y día.
     */
    public void invalidar(Long negocioId, Long recursoId, LocalDate fecha) {
        redis.delete(clave(negocioId, recursoId, fecha));
    }

    static String clave(Long negocioId, Long recursoId, LocalDate fecha) {
        return "disponibilidad:" + negocioId + ":" + recursoId + ":" + fecha;
    }

}
