package com.reservas.api.limite;

import com.reservas.api.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LimitadorEnRedisTests {

    // Un prefijo distinto por prueba: Redis no se limpia entre ellas
    private final String prefijo = "prueba-" + UUID.randomUUID();
    private final RelojMovible reloj = new RelojMovible();
    private final Limitador sinRespaldo = clave -> {
        throw new AssertionError("No debía usarse el respaldo");
    };

    @Autowired
    StringRedisTemplate redis;

    private LimitadorEnRedis limitador(int porMinuto) {
        return new LimitadorEnRedis(redis, prefijo, porMinuto, reloj, sinRespaldo);
    }

    @Test
    void admiteLaRafagaHastaElLimiteYLuegoIndicaCuantoEsperar() {
        LimitadorEnRedis limitador = limitador(3);
        agotar(limitador, "a", 3);

        assertThat(limitador.consumir("a")).contains(Duration.ofSeconds(20));
    }

    @Test
    void lasFichasSeReponenDeFormaContinua() {
        LimitadorEnRedis limitador = limitador(3);
        agotar(limitador, "a", 3);

        reloj.avanzar(Duration.ofSeconds(19));
        assertThat(limitador.consumir("a")).contains(Duration.ofSeconds(1));

        reloj.avanzar(Duration.ofSeconds(1));
        assertThat(limitador.consumir("a")).isEmpty();
        assertThat(limitador.consumir("a")).isPresent();
    }

    @Test
    void trasUnaPausaLargaNoSeAcumulanMasFichasQueElLimite() {
        LimitadorEnRedis limitador = limitador(3);
        agotar(limitador, "a", 3);

        reloj.avanzar(Duration.ofHours(1));

        agotar(limitador, "a", 3);
        assertThat(limitador.consumir("a")).isPresent();
    }

    @Test
    void unLimiteQueNoDivideElMinutoEnExactoTambienReponeBien() {
        LimitadorEnRedis limitador = limitador(7);
        agotar(limitador, "a", 7);

        // Una ficha cuesta 60/7 s = 8,57 s: hay que esperar 9 s, redondeando hacia arriba
        assertThat(limitador.consumir("a")).contains(Duration.ofSeconds(9));
        reloj.avanzar(Duration.ofSeconds(9));
        assertThat(limitador.consumir("a")).isEmpty();
    }

    @Test
    void cadaClaveTieneSuPropioCubo() {
        LimitadorEnRedis limitador = limitador(2);
        agotar(limitador, "a", 2);

        assertThat(limitador.consumir("a")).isPresent();
        assertThat(limitador.consumir("b")).isEmpty();
    }

    @Test
    void dosInstanciasComparteLosContadores() {
        LimitadorEnRedis primera = limitador(3);
        LimitadorEnRedis segunda = limitador(3);

        assertThat(primera.consumir("a")).isEmpty();
        assertThat(segunda.consumir("a")).isEmpty();
        assertThat(primera.consumir("a")).isEmpty();

        assertThat(segunda.consumir("a")).isPresent();
        assertThat(primera.consumir("a")).isPresent();
    }

    @Test
    void conPeticionesSimultaneasPasanExactamenteLasQueCaben() throws Exception {
        LimitadorEnRedis limitador = limitador(10);
        int hilos = 50;
        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        CountDownLatch salida = new CountDownLatch(1);
        List<Future<Boolean>> resultados = new ArrayList<>();
        for (int i = 0; i < hilos; i++) {
            resultados.add(pool.submit(() -> {
                salida.await();
                return limitador.consumir("a").isEmpty();
            }));
        }
        salida.countDown();

        long admitidas = 0;
        for (Future<Boolean> resultado : resultados) {
            if (resultado.get(30, TimeUnit.SECONDS)) {
                admitidas++;
            }
        }
        pool.shutdownNow();

        assertThat(admitidas).isEqualTo(10);
    }

    @Test
    void elCuboCaducaSoloParaNoAcumularClaves() {
        limitador(3).consumir("a");

        Long ttl = redis.getExpire(LimitadorEnRedis.claveEnRedis(prefijo, "a"), TimeUnit.MILLISECONDS);

        assertThat(ttl).isBetween(1L, 60_000L);
    }

    @Test
    void siRedisNoRespondeUsaElLimitadorDeRespaldo() {
        StringRedisTemplate caido = Mockito.mock(StringRedisTemplate.class, invocacion -> {
            throw new RedisConnectionFailureException("Redis caído");
        });
        LimitadorEnRedis limitador = new LimitadorEnRedis(caido, prefijo, 3, reloj,
                new LimitadorDePeticiones(3, reloj));

        agotar(limitador, "a", 3);

        assertThat(limitador.consumir("a")).contains(Duration.ofSeconds(20));
    }

    @Test
    void trasUnFalloNoInsisteEnRedisHastaQuePaseLaPausa() {
        StringRedisTemplate caido = Mockito.mock(StringRedisTemplate.class, invocacion -> {
            throw new RedisConnectionFailureException("Redis caído");
        });
        LimitadorEnRedis limitador = new LimitadorEnRedis(caido, prefijo, 100, reloj,
                new LimitadorDePeticiones(100, reloj));

        limitador.consumir("a");
        int intentos = Mockito.mockingDetails(caido).getInvocations().size();
        limitador.consumir("a");
        limitador.consumir("a");
        assertThat(Mockito.mockingDetails(caido).getInvocations()).hasSize(intentos);

        reloj.avanzar(Duration.ofSeconds(10));
        limitador.consumir("a");
        assertThat(Mockito.mockingDetails(caido).getInvocations()).hasSizeGreaterThan(intentos);
    }

    private void agotar(Limitador limitador, String clave, int veces) {
        for (int i = 0; i < veces; i++) {
            assertThat(limitador.consumir(clave)).isEmpty();
        }
    }

}
