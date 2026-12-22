package com.reservas.api.disponibilidad;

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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Sin @Transactional a propósito: la caché se invalida solo cuando la reserva se confirma de verdad.
// Hoy es domingo 2026-11-01 a las 11:00 en Bogotá; el lunes abre de 09:00 a 13:00 locales (14:00Z a 18:00Z).
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class,
        InvalidacionDeDisponibilidadTests.RelojFijo.class,
        AutenticacionDePrueba.ComoAdmin.class})
class InvalidacionDeDisponibilidadTests {

    private static final LocalDate LUNES = LocalDate.parse("2026-11-09");
    private static final LocalDate OTRO_LUNES = LocalDate.parse("2026-11-16");
    private static final String NUEVE = "2026-11-09T14:00:00Z";
    private static final String ONCE = "2026-11-09T16:00:00Z";
    private static final String NUEVE_DEL_OTRO_LUNES = "2026-11-16T14:00:00Z";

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
    @Autowired StringRedisTemplate redis;

    private Negocio negocio;
    private Recurso recurso;
    private Recurso otroRecurso;
    private Servicio servicio;

    @BeforeEach
    void prepararNegocio() {
        negocio = negocios.save(new Negocio("Barbería", null, "America/Bogota", admin.id()));
        recurso = recursos.save(new Recurso(negocio.getId(), "Sillón 1", true));
        otroRecurso = recursos.save(new Recurso(negocio.getId(), "Sillón 2", true));
        servicio = servicios.save(new Servicio(negocio.getId(), "Corte", 60, new BigDecimal("25.00"), true));
        horarios.save(new Horario(negocio.getId(), (short) 1, LocalTime.of(9, 0), LocalTime.of(13, 0)));
    }

    @Test
    void reservarInvalidaLaConsultaDeEseDia() throws Exception {
        assertThat(consultar(recurso, LUNES)).contains(NUEVE);
        assertThat(estaEnCache(recurso, LUNES)).isTrue();

        reservar(recurso, NUEVE);

        assertThat(estaEnCache(recurso, LUNES)).isFalse();
        assertThat(consultar(recurso, LUNES)).doesNotContain(NUEVE);
    }

    @Test
    void cancelarLiberaElTurnoEnLaConsulta() throws Exception {
        long id = reservar(recurso, NUEVE);
        assertThat(consultar(recurso, LUNES)).doesNotContain(NUEVE);

        mockMvc.perform(post("/negocios/" + negocio.getId() + "/reservas/" + id + "/cancelar"))
                .andExpect(status().isOk());

        assertThat(estaEnCache(recurso, LUNES)).isFalse();
        assertThat(consultar(recurso, LUNES)).contains(NUEVE);
    }

    @Test
    void reprogramarInvalidaElDiaViejoYElNuevo() throws Exception {
        long id = reservar(recurso, NUEVE);
        consultar(recurso, LUNES);
        consultar(recurso, OTRO_LUNES);
        assertThat(estaEnCache(recurso, LUNES)).isTrue();
        assertThat(estaEnCache(recurso, OTRO_LUNES)).isTrue();

        reprogramar(id, NUEVE_DEL_OTRO_LUNES);

        assertThat(estaEnCache(recurso, LUNES)).isFalse();
        assertThat(estaEnCache(recurso, OTRO_LUNES)).isFalse();
        assertThat(consultar(recurso, LUNES)).contains(NUEVE);
        assertThat(consultar(recurso, OTRO_LUNES)).doesNotContain(NUEVE_DEL_OTRO_LUNES);
    }

    @Test
    void reprogramarEnElMismoDiaTambienActualizaLaConsulta() throws Exception {
        long id = reservar(recurso, NUEVE);
        consultar(recurso, LUNES);

        reprogramar(id, ONCE);

        String despues = consultar(recurso, LUNES);
        // El turno adyacente 15:00Z-16:00Z tiene fin = ONCE, así que se comprueba el inicio
        assertThat(despues)
                .contains("\"inicio\":\"" + NUEVE + "\"")
                .doesNotContain("\"inicio\":\"" + ONCE + "\"");
    }

    @Test
    void unaReservaEnOtroRecursoNoTocaLaCacheDeEste() throws Exception {
        consultar(recurso, LUNES);

        reservar(otroRecurso, NUEVE);

        assertThat(estaEnCache(recurso, LUNES)).isTrue();
    }

    @Test
    void unaReservaRechazadaNoInvalidaNada() throws Exception {
        reservar(recurso, NUEVE);
        consultar(recurso, LUNES);

        mockMvc.perform(post("/negocios/" + negocio.getId() + "/reservas")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo(recurso, NUEVE)))
                .andExpect(status().isConflict());

        assertThat(estaEnCache(recurso, LUNES)).isTrue();
    }

    private String consultar(Recurso r, LocalDate fecha) throws Exception {
        return mockMvc.perform(get("/negocios/" + negocio.getId() + "/recursos/" + r.getId() + "/disponibilidad")
                        .param("servicioId", servicio.getId().toString())
                        .param("fecha", fecha.toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private boolean estaEnCache(Recurso r, LocalDate fecha) {
        return redis.hasKey(CacheDeDisponibilidad.clave(negocio.getId(), r.getId(), fecha));
    }

    private long reservar(Recurso r, String inicio) throws Exception {
        String respuesta = mockMvc.perform(post("/negocios/" + negocio.getId() + "/reservas")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo(r, inicio)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Matcher id = Pattern.compile("\"id\":(\\d+)").matcher(respuesta);
        assertThat(id.find()).isTrue();
        return Long.parseLong(id.group(1));
    }

    private void reprogramar(long id, String inicio) throws Exception {
        mockMvc.perform(post("/negocios/" + negocio.getId() + "/reservas/" + id + "/reprogramar")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inicio\": \"%s\"}".formatted(inicio)))
                .andExpect(status().isOk());
    }

    private String cuerpo(Recurso r, String inicio) {
        return """
                {"servicioId": %d, "recursoId": %d, "inicio": "%s"}
                """.formatted(servicio.getId(), r.getId(), inicio);
    }

}
