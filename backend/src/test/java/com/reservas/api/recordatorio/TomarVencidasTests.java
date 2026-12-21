package com.reservas.api.recordatorio;

import com.reservas.api.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

// Se pasa "ahora" como argumento, así los arrendamientos se prueban sin esperar de verdad
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TomarVencidasTests {

    private static final Instant AHORA = Instant.parse("2026-12-01T12:00:00Z");
    private static final Duration ARRENDAMIENTO = Duration.ofMinutes(5);

    @Autowired ColaDeRecordatorios cola;
    @Autowired StringRedisTemplate redis;

    @BeforeEach
    void vaciarCola() {
        redis.delete(ColaDeRecordatorios.CLAVE);
    }

    @Test
    void tomaSoloLasVencidasYLasMasAntiguasPrimero() {
        agregar(1L, AHORA.minusSeconds(60));
        agregar(2L, AHORA.minusSeconds(600));
        agregar(3L, AHORA.plusSeconds(60));

        List<Long> tomadas = cola.tomarVencidas(AHORA, 10, ARRENDAMIENTO);

        assertThat(tomadas).containsExactly(2L, 1L);
    }

    @Test
    void respetaElMaximo() {
        for (long id = 1; id <= 5; id++) {
            agregar(id, AHORA.minusSeconds(100 - id));
        }

        assertThat(cola.tomarVencidas(AHORA, 2, ARRENDAMIENTO)).containsExactly(1L, 2L);
    }

    @Test
    void lasTomadasNoSeVuelvenATomarMientrasDuraElArrendamiento() {
        agregar(1L, AHORA.minusSeconds(60));

        assertThat(cola.tomarVencidas(AHORA, 10, ARRENDAMIENTO)).containsExactly(1L);
        assertThat(cola.tomarVencidas(AHORA.plusSeconds(60), 10, ARRENDAMIENTO)).isEmpty();
    }

    @Test
    void siElTrabajadorCaeLaTareaReapareceCuandoVenceElArrendamiento() {
        agregar(1L, AHORA.minusSeconds(60));
        cola.tomarVencidas(AHORA, 10, ARRENDAMIENTO);

        assertThat(cola.tomarVencidas(AHORA.plus(ARRENDAMIENTO).plusSeconds(1), 10, ARRENDAMIENTO))
                .containsExactly(1L);
    }

    @Test
    void unaTareaTerminadaYQuitadaNoVuelve() {
        agregar(1L, AHORA.minusSeconds(60));
        cola.tomarVencidas(AHORA, 10, ARRENDAMIENTO);

        cola.quitar(1L);

        assertThat(cola.tomarVencidas(AHORA.plus(ARRENDAMIENTO).plusSeconds(1), 10, ARRENDAMIENTO)).isEmpty();
    }

    @Test
    void variosTrabajadoresNuncaTomanLaMismaTarea() throws Exception {
        int total = 300;
        for (long id = 1; id <= total; id++) {
            agregar(id, AHORA.minusSeconds(1000 - id));
        }

        ExecutorService hilos = Executors.newFixedThreadPool(8);
        try {
            List<Callable<List<Long>>> trabajadores = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                trabajadores.add(() -> {
                    List<Long> mias = new ArrayList<>();
                    List<Long> lote;
                    while (!(lote = cola.tomarVencidas(AHORA, 7, ARRENDAMIENTO)).isEmpty()) {
                        mias.addAll(lote);
                    }
                    return mias;
                });
            }
            List<Long> todas = new ArrayList<>();
            for (Future<List<Long>> resultado : hilos.invokeAll(trabajadores)) {
                todas.addAll(resultado.get());
            }

            assertThat(todas).hasSize(total).doesNotHaveDuplicates();
        } finally {
            hilos.shutdownNow();
        }
    }

    private void agregar(Long id, Instant enviarEn) {
        redis.opsForZSet().add(ColaDeRecordatorios.CLAVE, id.toString(), enviarEn.toEpochMilli());
    }

}
