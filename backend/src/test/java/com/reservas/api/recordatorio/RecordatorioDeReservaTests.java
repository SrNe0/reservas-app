package com.reservas.api.recordatorio;

import com.reservas.api.AutenticacionDePrueba;
import com.reservas.api.TestcontainersConfiguration;
import com.reservas.api.horario.Horario;
import com.reservas.api.horario.HorarioRepository;
import com.reservas.api.negocio.Negocio;
import com.reservas.api.negocio.NegocioRepository;
import com.reservas.api.recurso.Recurso;
import com.reservas.api.recurso.RecursoRepository;
import com.reservas.api.servicio.Servicio;
import com.reservas.api.servicio.ServicioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Sin @Transactional a propósito: el aviso solo se encola si la reserva se confirma de verdad en la base.
// Hoy es domingo 2026-11-01 a las 11:00 en Bogotá (16:00 UTC); el lunes abre de 09:00 a 13:00 locales.
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class,
        RecordatorioDeReservaTests.RelojFijo.class,
        AutenticacionDePrueba.ComoAdmin.class})
class RecordatorioDeReservaTests {

    private static final Instant LUNES_09_LOCAL = Instant.parse("2026-11-09T14:00:00Z");

    @TestConfiguration
    static class RelojFijo {

        @Bean
        @Primary
        Clock relojFijo() {
            return Clock.fixed(Instant.parse("2026-11-01T16:00:00Z"), ZoneOffset.UTC);
        }

    }

    @Autowired AutenticacionDePrueba.Administrador admin;
    @Autowired MockMvc mockMvc;
    @Autowired NegocioRepository negocios;
    @Autowired RecursoRepository recursos;
    @Autowired ServicioRepository servicios;
    @Autowired HorarioRepository horarios;
    @Autowired ColaDeRecordatorios cola;

    private Negocio negocio;
    private Recurso recurso;
    private Servicio servicio;

    @BeforeEach
    void prepararNegocio() {
        negocio = negocios.save(new Negocio("Barbería", null, "America/Bogota", admin.id()));
        recurso = recursos.save(new Recurso(negocio.getId(), "Sillón 1", true));
        servicio = servicios.save(new Servicio(negocio.getId(), "Corte", 60, new BigDecimal("25.00"), true));
        horarios.save(new Horario(negocio.getId(), (short) 1, LocalTime.of(9, 0), LocalTime.of(13, 0)));
    }

    @Test
    void alReservarSeProgramaElAvisoVeinticuatroHorasAntes() throws Exception {
        long id = reservar(LUNES_09_LOCAL);

        assertThat(cola.puntaje(id)).isEqualTo((double) LUNES_09_LOCAL.minusSeconds(86400).toEpochMilli());
    }

    @Test
    void alReprogramarSeMueveElAvisoYSiQuedaAMenosDeUnDiaSeRetira() throws Exception {
        long id = reservar(LUNES_09_LOCAL);

        Instant masTarde = LUNES_09_LOCAL.plusSeconds(3600);
        reprogramar(id, masTarde);
        assertThat(cola.puntaje(id)).isEqualTo((double) masTarde.minusSeconds(86400).toEpochMilli());

        // Mañana lunes 2026-11-02 a las 09:00 locales: faltan 22 h
        reprogramar(id, Instant.parse("2026-11-02T14:00:00Z"));
        assertThat(cola.puntaje(id)).isNull();
    }

    @Test
    void alCancelarSeRetiraElAviso() throws Exception {
        long id = reservar(LUNES_09_LOCAL);

        mockMvc.perform(post("/negocios/" + negocio.getId() + "/reservas/" + id + "/cancelar"))
                .andExpect(status().isOk());

        assertThat(cola.puntaje(id)).isNull();
    }

    @Test
    void unaReservaRechazadaNoDejaAvisoEnLaCola() throws Exception {
        reservar(LUNES_09_LOCAL);
        long antes = tamanoDeLaCola();

        // Mismo turno, mismo recurso: el segundo intento falla con 409 y no debe encolar nada
        mockMvc.perform(post("/negocios/" + negocio.getId() + "/reservas")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo(LUNES_09_LOCAL)))
                .andExpect(status().isConflict());

        assertThat(tamanoDeLaCola()).isEqualTo(antes);
    }

    private long tamanoDeLaCola() {
        return cola.tamano();
    }

    private long reservar(Instant inicio) throws Exception {
        String respuesta = mockMvc.perform(post("/negocios/" + negocio.getId() + "/reservas")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo(inicio)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Matcher id = Pattern.compile("\"id\":(\\d+)").matcher(respuesta);
        assertThat(id.find()).isTrue();
        return Long.parseLong(id.group(1));
    }

    private void reprogramar(long id, Instant inicio) throws Exception {
        mockMvc.perform(post("/negocios/" + negocio.getId() + "/reservas/" + id + "/reprogramar")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inicio\": \"%s\"}".formatted(inicio)))
                .andExpect(status().isOk());
    }

    private String cuerpo(Instant inicio) {
        return """
                {"servicioId": %d, "recursoId": %d, "inicio": "%s"}
                """.formatted(servicio.getId(), recurso.getId(), inicio);
    }

}
