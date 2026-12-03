package com.reservas.api.limite;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LimitadorDePeticionesTests {

    private final RelojMovible reloj = new RelojMovible();
    private final LimitadorDePeticiones limitador = new LimitadorDePeticiones(3, reloj);

    @Test
    void admiteLaRafagaHastaElLimiteYLuegoIndicaCuantoEsperar() {
        agotar("a");

        assertThat(limitador.consumir("a")).contains(Duration.ofSeconds(20));
    }

    @Test
    void lasFichasSeReponenDeFormaContinua() {
        agotar("a");

        reloj.avanzar(Duration.ofSeconds(19));
        assertThat(limitador.consumir("a")).contains(Duration.ofSeconds(1));

        reloj.avanzar(Duration.ofSeconds(1));
        assertThat(limitador.consumir("a")).isEmpty();
        assertThat(limitador.consumir("a")).isPresent();
    }

    @Test
    void trasUnaPausaLargaNoSeAcumulanMasFichasQueElLimite() {
        agotar("a");

        reloj.avanzar(Duration.ofHours(1));

        agotar("a");
        assertThat(limitador.consumir("a")).isPresent();
    }

    @Test
    void cadaClaveTieneSuPropioCubo() {
        agotar("a");

        assertThat(limitador.consumir("b")).isEmpty();
    }

    @Test
    void olvidaLasClavesInactivas() {
        limitador.consumir("a");
        limitador.consumir("b");

        reloj.avanzar(Duration.ofMinutes(1));
        limitador.consumir("c");

        assertThat(limitador.clavesEnMemoria()).isEqualTo(1);
    }

    @Test
    void conCienHilosSoloPasanLasPeticionesDelLimite() throws Exception {
        LimitadorDePeticiones diez = new LimitadorDePeticiones(10, reloj);
        ExecutorService ejecutor = Executors.newFixedThreadPool(20);
        CountDownLatch salida = new CountDownLatch(1);
        try {
            List<Future<Boolean>> resultados = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                resultados.add(ejecutor.submit(() -> {
                    salida.await();
                    return diez.consumir("a").isEmpty();
                }));
            }
            salida.countDown();

            int admitidas = 0;
            for (Future<Boolean> resultado : resultados) {
                if (resultado.get(10, TimeUnit.SECONDS)) {
                    admitidas++;
                }
            }
            assertThat(admitidas).isEqualTo(10);
        } finally {
            ejecutor.shutdownNow();
        }
    }

    @Test
    void unLimiteMenorQueUnoNoSeAcepta() {
        assertThatThrownBy(() -> new LimitadorDePeticiones(0, reloj)).isInstanceOf(IllegalArgumentException.class);
    }

    private void agotar(String clave) {
        for (int i = 0; i < 3; i++) {
            assertThat(limitador.consumir(clave)).isEmpty();
        }
    }

}
