package com.reservas.api.disponibilidad;

import com.reservas.api.TestcontainersConfiguration;
import com.reservas.api.horario.Horario;
import com.reservas.api.horario.HorarioRepository;
import com.reservas.api.negocio.Negocio;
import com.reservas.api.negocio.NegocioRepository;
import com.reservas.api.recurso.Recurso;
import com.reservas.api.recurso.RecursoRepository;
import com.reservas.api.reserva.Reserva;
import com.reservas.api.reserva.ReservaRepository;
import com.reservas.api.servicio.Servicio;
import com.reservas.api.servicio.ServicioRepository;
import com.reservas.api.usuario.Rol;
import com.reservas.api.usuario.Usuario;
import com.reservas.api.usuario.UsuarioRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// @Transactional: este contexto lo comparten otras pruebas y no debe dejar filas en la base
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class CacheDeDisponibilidadTests {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    @Autowired CacheDeDisponibilidad cache;
    @Autowired DisponibilidadService disponibilidad;
    @Autowired StringRedisTemplate redis;
    @Autowired JsonMapper json;
    @Autowired UsuarioRepository usuarios;
    @Autowired NegocioRepository negocios;
    @Autowired RecursoRepository recursos;
    @Autowired ServicioRepository servicios;
    @Autowired HorarioRepository horarios;
    @Autowired ReservaRepository reservas;

    private static DisponibilidadResponse respuesta() {
        Instant inicio = Instant.parse("2026-12-28T14:00:00Z");
        return new DisponibilidadResponse(LocalDate.parse("2026-12-28"), "America/Bogota", 60,
                List.of(new Tramo(inicio, inicio.plus(1, ChronoUnit.HOURS))));
    }

    @Test
    void guardaYDevuelveLaMismaRespuesta() {
        LocalDate fecha = LocalDate.parse("2026-12-28");
        long negocio = idUnico();

        assertThat(cache.obtener(negocio, 1L, 1L, fecha)).isEmpty();

        cache.guardar(negocio, 1L, 1L, fecha, respuesta());

        assertThat(cache.obtener(negocio, 1L, 1L, fecha)).contains(respuesta());
    }

    @Test
    void cadaServicioTieneSuPropioCampoDentroDelMismoHash() {
        LocalDate fecha = LocalDate.parse("2026-12-28");
        long negocio = idUnico();

        cache.guardar(negocio, 1L, 1L, fecha, respuesta());

        assertThat(cache.obtener(negocio, 1L, 2L, fecha)).isEmpty();
        assertThat(cache.obtener(negocio, 2L, 1L, fecha)).isEmpty();
        assertThat(cache.obtener(negocio, 1L, 1L, fecha.plusDays(1))).isEmpty();
    }

    @Test
    void laRespuestaCaducaConElTtl() {
        LocalDate fecha = LocalDate.parse("2026-12-28");
        long negocio = idUnico();

        cache.guardar(negocio, 1L, 1L, fecha, respuesta());

        Long segundos = redis.getExpire(CacheDeDisponibilidad.clave(negocio, 1L, fecha), TimeUnit.SECONDS);
        assertThat(segundos).isBetween(1L, Duration.ofMinutes(2).toSeconds());
    }

    @Test
    void escribirOtroServicioNoAlargaLaVidaDelHash() {
        LocalDate fecha = LocalDate.parse("2026-12-28");
        long negocio = idUnico();
        String clave = CacheDeDisponibilidad.clave(negocio, 1L, fecha);
        cache.guardar(negocio, 1L, 1L, fecha, respuesta());
        redis.expire(clave, Duration.ofSeconds(30));

        cache.guardar(negocio, 1L, 2L, fecha, respuesta());

        assertThat(redis.getExpire(clave, TimeUnit.SECONDS)).isLessThanOrEqualTo(30L);
    }

    @Test
    void unValorIlegibleSeTrataComoQueNoEstaEnLaCache() {
        LocalDate fecha = LocalDate.parse("2026-12-28");
        long negocio = idUnico();
        redis.opsForHash().put(CacheDeDisponibilidad.clave(negocio, 1L, fecha), "1", "esto no es json");

        assertThat(cache.obtener(negocio, 1L, 1L, fecha)).isEmpty();
    }

    @Test
    void siRedisFallaNoSePropagaElError() {
        StringRedisTemplate roto = mock(StringRedisTemplate.class);
        when(roto.opsForHash()).thenThrow(new IllegalStateException("Redis caído"));
        when(roto.execute(org.mockito.ArgumentMatchers.<org.springframework.data.redis.core.script.RedisScript<Long>>any(),
                org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.<Object[]>any()))
                .thenThrow(new IllegalStateException("Redis caído"));
        CacheDeDisponibilidad sinRedis = new CacheDeDisponibilidad(roto, json, Duration.ofMinutes(2));

        assertThat(sinRedis.obtener(1L, 1L, 1L, LocalDate.parse("2026-12-28"))).isEmpty();
        sinRedis.guardar(1L, 1L, 1L, LocalDate.parse("2026-12-28"), respuesta()); // no lanza
    }

    @Test
    void laSegundaConsultaSaleDeLaCacheAunqueLaBaseCambie() {
        Usuario dueno = usuarios.save(new Usuario("d-" + UUID.randomUUID() + "@correo.test", "!", "Dueña", Rol.NEGOCIO));
        Negocio negocio = negocios.save(new Negocio("Barbería", null, "America/Bogota", dueno.getId()));
        Recurso recurso = recursos.save(new Recurso(negocio.getId(), "Sillón 1", true));
        Servicio servicio = servicios.save(new Servicio(negocio.getId(), "Corte", 60, BigDecimal.TEN, true));
        LocalDate fecha = LocalDate.now(BOGOTA).plusDays(3);
        horarios.save(new Horario(negocio.getId(), (short) fecha.getDayOfWeek().getValue(),
                LocalTime.of(9, 0), LocalTime.of(13, 0)));
        Instant nueve = fecha.atTime(9, 0).atZone(BOGOTA).toInstant();

        DisponibilidadResponse primera = disponibilidad.consultar(negocio.getId(), recurso.getId(), servicio.getId(), fecha);
        assertThat(primera.turnos()).extracting(Tramo::inicio).contains(nueve);

        // Se ocupa el turno saltándose el servicio (sin eventos): lo único que puede hacer que la
        // consulta lo siga mostrando libre es que no esté leyendo de la base
        reservas.save(new Reserva(negocio.getId(), servicio.getId(), recurso.getId(), nueve,
                nueve.plus(1, ChronoUnit.HOURS), BigDecimal.TEN, dueno.getId()));

        DisponibilidadResponse segunda = disponibilidad.consultar(negocio.getId(), recurso.getId(), servicio.getId(), fecha);
        assertThat(segunda).isEqualTo(primera);
    }

    private static long idUnico() {
        return Math.abs(UUID.randomUUID().getMostSignificantBits());
    }

}
