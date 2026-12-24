package com.reservas.api.limite;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Token bucket cuyo estado vive en Redis, de modo que todas las instancias de la API comparten los
 * mismos contadores. Si Redis no responde, usa el limitador de respaldo (el de memoria, por instancia):
 * se pierde precisión, pero no se queda sin límite ni se rechaza a todo el mundo.
 */
public class LimitadorEnRedis implements Limitador {

    private static final Logger log = LoggerFactory.getLogger(LimitadorEnRedis.class);

    // Con Redis caído cada intento cuesta hasta el timeout de la conexión; tras un fallo no se insiste
    // en cada petición, solo cuando pasa la pausa
    private static final Duration PAUSA_TRAS_FALLO = Duration.ofSeconds(10);

    // Atómico en Redis: mide el crédito en (milisegundos * porMinuto) para operar solo con enteros exactos.
    // Devuelve 0 si la petición pasa, o los milisegundos de espera redondeados hacia arriba si no.
    private static final RedisScript<Long> CONSUMIR = RedisScript.of("""
            local clave = KEYS[1]
            local ahora = tonumber(ARGV[1])
            local porMinuto = tonumber(ARGV[2])
            local coste = 60000
            local capacidad = coste * porMinuto

            local datos = redis.call('HMGET', clave, 'credito', 'actualizado')
            local credito = tonumber(datos[1])
            local actualizado = tonumber(datos[2])

            if not credito or not actualizado then
                credito = capacidad
                actualizado = ahora
            else
                local transcurrido = math.max(0, ahora - actualizado)
                if transcurrido > coste then
                    transcurrido = coste
                end
                credito = math.min(capacidad, credito + transcurrido * porMinuto)
            end

            local espera = 0
            if credito >= coste then
                credito = credito - coste
            else
                local faltante = coste - credito
                espera = math.floor((faltante + porMinuto - 1) / porMinuto)
            end

            redis.call('HSET', clave, 'credito', credito, 'actualizado', ahora)
            redis.call('PEXPIRE', clave, coste)
            return espera
            """, Long.class);

    private final StringRedisTemplate redis;
    private final String prefijo;
    private final int porMinuto;
    private final Clock reloj;
    private final Limitador respaldo;
    private final AtomicReference<Instant> sinRedisHasta = new AtomicReference<>(Instant.MIN);

    public LimitadorEnRedis(StringRedisTemplate redis, String prefijo, int porMinuto, Clock reloj,
                            Limitador respaldo) {
        if (porMinuto < 1) {
            throw new IllegalArgumentException("El límite por minuto debe ser al menos 1");
        }
        this.redis = redis;
        this.prefijo = prefijo;
        this.porMinuto = porMinuto;
        this.reloj = reloj;
        this.respaldo = respaldo;
    }

    @Override
    public Optional<Duration> consumir(String clave) {
        Instant ahora = reloj.instant();
        if (ahora.isBefore(sinRedisHasta.get())) {
            return respaldo.consumir(clave);
        }
        try {
            return consumirEnRedis(clave);
        } catch (DataAccessException e) {
            sinRedisHasta.set(ahora.plus(PAUSA_TRAS_FALLO));
            log.warn("Redis no responde; el límite de '{}' usa el contador de esta instancia durante {} s",
                    prefijo, PAUSA_TRAS_FALLO.toSeconds(), e);
            return respaldo.consumir(clave);
        }
    }

    private Optional<Duration> consumirEnRedis(String clave) {
        Long esperaMs = redis.execute(
                CONSUMIR,
                List.of(claveEnRedis(prefijo, clave)),
                String.valueOf(reloj.instant().toEpochMilli()),
                String.valueOf(porMinuto));
        if (esperaMs == null || esperaMs <= 0) {
            return Optional.empty();
        }
        return Optional.of(Duration.ofSeconds(Math.ceilDiv(esperaMs, 1000L)));
    }

    static String claveEnRedis(String prefijo, String clave) {
        return "limite:" + prefijo + ":" + clave;
    }

}
