package com.reservas.api.limite;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Token bucket en memoria: cada clave tiene un cubo con tantas fichas como peticiones admite por
 * minuto. Cada petición gasta una y las fichas se reponen de forma continua, así que se tolera una
 * ráfaga corta sin permitir un ritmo sostenido mayor que el límite.
 *
 * <p>El contenido del cubo se guarda como tiempo (nanosegundos enteros) y no como fichas decimales,
 * para que la reposición sea exacta: un cubo lleno vale un minuto y cada petición cuesta
 * {@code minuto / porMinuto}.
 */
public class LimitadorDePeticiones {

    private static final Duration VENTANA = Duration.ofMinutes(1);

    private final long coste;
    private final long capacidad;
    private final Clock reloj;
    private final Map<String, Cubo> cubos = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> ultimaLimpieza;

    public LimitadorDePeticiones(int porMinuto, Clock reloj) {
        if (porMinuto < 1) {
            throw new IllegalArgumentException("El límite por minuto debe ser al menos 1");
        }
        this.coste = VENTANA.toNanos() / porMinuto;
        this.capacidad = coste * porMinuto;
        this.reloj = reloj;
        this.ultimaLimpieza = new AtomicReference<>(reloj.instant());
    }

    /** Gasta una ficha. Vacío si la petición pasa; si no, cuánto falta para que haya una disponible. */
    public Optional<Duration> consumir(String clave) {
        Instant ahora = reloj.instant();
        limpiarInactivos(ahora);

        Duration[] espera = new Duration[1];
        // compute es atómico por clave: dos hilos no pueden gastar la misma ficha
        cubos.compute(clave, (k, cubo) -> {
            long credito = cubo == null ? capacidad : repuesto(cubo, ahora);
            if (credito >= coste) {
                return new Cubo(credito - coste, ahora);
            }
            espera[0] = enSegundosHaciaArriba(coste - credito);
            return new Cubo(credito, ahora);
        });
        return Optional.ofNullable(espera[0]);
    }

    int clavesEnMemoria() {
        return cubos.size();
    }

    private long repuesto(Cubo cubo, Instant ahora) {
        long transcurrido = Math.max(0, Duration.between(cubo.actualizado(), ahora).toNanos());
        // Se acota antes de sumar para que una pausa enorme no desborde el long
        return Math.min(capacidad, cubo.credito() + Math.min(transcurrido, capacidad));
    }

    // Retry-After va en segundos enteros: redondear hacia abajo invitaría a reintentar demasiado pronto
    private static Duration enSegundosHaciaArriba(long nanos) {
        return Duration.ofSeconds(Math.ceilDiv(nanos, 1_000_000_000L));
    }

    // Tras un minuto sin uso un cubo vuelve a estar lleno, así que olvidarlo no cambia nada
    private void limpiarInactivos(Instant ahora) {
        Instant anterior = ultimaLimpieza.get();
        if (Duration.between(anterior, ahora).compareTo(VENTANA) < 0) {
            return;
        }
        // Solo el hilo que gana el compareAndSet hace el barrido; los demás siguen sin esperar
        if (!ultimaLimpieza.compareAndSet(anterior, ahora)) {
            return;
        }
        cubos.values().removeIf(cubo -> Duration.between(cubo.actualizado(), ahora).compareTo(VENTANA) >= 0);
    }

    private record Cubo(long credito, Instant actualizado) {
    }

}
