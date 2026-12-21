package com.reservas.api.recordatorio;

import com.reservas.api.TestcontainersConfiguration;
import com.reservas.api.reserva.ReservaCancelada;
import com.reservas.api.reserva.ReservaProgramada;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ColaDeRecordatoriosTests {

    @Autowired ColaDeRecordatorios cola;
    @Autowired StringRedisTemplate redis;
    @Autowired ApplicationEventPublisher eventos;
    @Autowired TransactionTemplate transaccion;

    @BeforeEach
    void vaciarCola() {
        redis.delete(ColaDeRecordatorios.CLAVE);
    }

    @Test
    void programaElAvisoVeinticuatroHorasAntesDelInicio() {
        Instant inicio = dentroDe(72);

        cola.programar(1L, inicio);

        assertThat(cola.puntaje(1L)).isEqualTo((double) inicio.minus(24, ChronoUnit.HOURS).toEpochMilli());
    }

    @Test
    void reprogramarCambiaLaHoraSinDuplicarLaTarea() {
        cola.programar(1L, dentroDe(72));
        Instant nuevo = dentroDe(96);

        cola.programar(1L, nuevo);

        assertThat(cola.puntaje(1L)).isEqualTo((double) nuevo.minus(24, ChronoUnit.HOURS).toEpochMilli());
        assertThat(redis.opsForZSet().zCard(ColaDeRecordatorios.CLAVE)).isEqualTo(1L);
    }

    @Test
    void reprogramarParaDentroDeMenosDeUnDiaRetiraElAvisoViejo() {
        cola.programar(1L, dentroDe(72));

        cola.programar(1L, dentroDe(10));

        assertThat(cola.puntaje(1L)).isNull();
    }

    @Test
    void reservarConMenosDeUnDiaNoProgramaNada() {
        cola.programar(1L, dentroDe(10));

        assertThat(redis.opsForZSet().zCard(ColaDeRecordatorios.CLAVE)).isZero();
    }

    @Test
    void quitarEliminaLaTarea() {
        cola.programar(1L, dentroDe(72));

        cola.quitar(1L);

        assertThat(cola.puntaje(1L)).isNull();
    }

    @Test
    void soloSeEncolaCuandoLaTransaccionConfirma() {
        transaccion.executeWithoutResult(estado -> {
            eventos.publishEvent(new ReservaProgramada(1L, dentroDe(72)));
            // Dentro de la transacción todavía no hay nada en Redis
            assertThat(cola.puntaje(1L)).isNull();
        });
        assertThat(cola.puntaje(1L)).isNotNull();

        transaccion.executeWithoutResult(estado -> {
            eventos.publishEvent(new ReservaProgramada(2L, dentroDe(72)));
            estado.setRollbackOnly();
        });
        assertThat(cola.puntaje(2L)).isNull();
    }

    @Test
    void cancelarRetiraLaTareaAlConfirmar() {
        cola.programar(1L, dentroDe(72));

        transaccion.executeWithoutResult(estado -> eventos.publishEvent(new ReservaCancelada(1L)));

        assertThat(cola.puntaje(1L)).isNull();
    }

    private static Instant dentroDe(long horas) {
        return Instant.now().plus(horas, ChronoUnit.HOURS);
    }

}
