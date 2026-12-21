package com.reservas.api.reserva;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ReservaTests {

    @Test
    void reprogramarLimpiaLaMarcaDeRecordatorioEnviado() {
        Instant inicio = Instant.parse("2027-01-10T15:00:00Z");
        Reserva reserva = new Reserva(1L, 1L, 1L, inicio, inicio.plusSeconds(1800), BigDecimal.TEN, 1L);
        // Sin pasar por la base: se fija la marca por reflexión para probar solo el comportamiento
        org.springframework.test.util.ReflectionTestUtils.setField(reserva, "recordatorioEnviadoEn", inicio);

        reserva.reprogramar(1L, inicio.plusSeconds(86400), inicio.plusSeconds(86400 + 1800));

        assertThat(reserva.getRecordatorioEnviadoEn()).isNull();
    }

}
