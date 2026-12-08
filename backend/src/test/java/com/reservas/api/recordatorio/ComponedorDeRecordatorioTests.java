package com.reservas.api.recordatorio;

import com.reservas.api.negocio.Negocio;
import com.reservas.api.reserva.Reserva;
import com.reservas.api.servicio.Servicio;
import com.reservas.api.usuario.Rol;
import com.reservas.api.usuario.Usuario;
import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

// Prueba unitaria: sin Spring, sin base de datos y sin Docker
class ComponedorDeRecordatorioTests {

    @Test
    void elCorreoDiceQuienQueYCuandoEnLaHoraDelNegocio() {
        Usuario cliente = new Usuario("ana@correo.test", "!", "Ana", Rol.CLIENTE);
        Negocio negocio = new Negocio("Barbería Central", null, "America/Bogota", 1L);
        Servicio servicio = new Servicio(1L, "Corte clásico", 30, BigDecimal.TEN, true);
        // 15 de diciembre de 2026 (martes) a las 02:00 UTC -> lunes 14 de diciembre de 2026 a las 21:00 en Bogotá (UTC-5)
        Instant inicio = Instant.parse("2026-12-15T02:00:00Z");
        Reserva reserva = new Reserva(1L, 1L, 1L, inicio, inicio.plusSeconds(1800), BigDecimal.TEN, 1L);

        SimpleMailMessage correo = ComponedorDeRecordatorio.componer(
                "no-responder@reservas.local", cliente, negocio, servicio, reserva);

        assertThat(correo.getFrom()).isEqualTo("no-responder@reservas.local");
        assertThat(correo.getTo()).containsExactly("ana@correo.test");
        assertThat(correo.getSubject()).contains("Barbería Central");
        assertThat(correo.getText())
                .contains("Ana")
                .contains("Barbería Central")
                .contains("Corte clásico")
                .contains("lunes 14 de diciembre de 2026, 21:00 (America/Bogota)")
                .doesNotContain("02:00");
    }

}
