package com.reservas.api.recordatorio;

import com.reservas.api.TestcontainersConfiguration;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
// @Transactional: este contexto lo comparten otras pruebas (p. ej. las que cuentan usuarios) y no debe dejar filas
@Import(TestcontainersConfiguration.class)
@Transactional
class RecuperadorDeRecordatoriosTests {

    @Autowired RecuperadorDeRecordatorios recuperador;
    @Autowired ColaDeRecordatorios cola;
    @Autowired StringRedisTemplate redis;
    @Autowired UsuarioRepository usuarios;
    @Autowired NegocioRepository negocios;
    @Autowired ServicioRepository servicios;
    @Autowired RecursoRepository recursos;
    @Autowired ReservaRepository reservas;

    @BeforeEach
    void vaciarCola() {
        redis.delete(ColaDeRecordatorios.CLAVE);
    }

    @Test
    void reencolaLaReservaConfirmadaQueNoEstabaEnLaCola() {
        Reserva reserva = crearReserva(dentroDe(72));

        recuperador.reencolarPerdidos();

        assertThat(cola.puntaje(reserva.getId()))
                .isEqualTo((double) reserva.getInicio().minus(24, ChronoUnit.HOURS).toEpochMilli());
    }

    @Test
    void noPisaUnaTareaQueYaEstaEnLaColaNiLaArrendada() {
        Reserva reserva = crearReserva(dentroDe(72));
        double arrendada = Instant.now().plusSeconds(300).toEpochMilli();
        redis.opsForZSet().add(ColaDeRecordatorios.CLAVE, reserva.getId().toString(), arrendada);

        recuperador.reencolarPerdidos();

        assertThat(cola.puntaje(reserva.getId())).isEqualTo(arrendada);
    }

    @Test
    void ignoraCanceladasYaAvisadasYLasQueTienenMenosDeUnDia() {
        Reserva cancelada = crearReserva(dentroDe(72));
        cancelada.cancelar();
        reservas.save(cancelada);
        Reserva avisada = crearReserva(dentroDe(72));
        reservas.marcarRecordatorioEnviado(avisada.getId(), Instant.now());
        Reserva cercana = crearReserva(dentroDe(10));

        recuperador.reencolarPerdidos();

        assertThat(cola.puntaje(cancelada.getId())).isNull();
        assertThat(cola.puntaje(avisada.getId())).isNull();
        assertThat(cola.puntaje(cercana.getId())).isNull();
    }

    @Test
    void recuperaUnAvisoAtrasadoPeroDentroDeLaTolerancia() {
        // Faltan 23,5 h: el aviso debió salir hace 30 minutos
        Reserva reserva = crearReserva(Instant.now().plus(23, ChronoUnit.HOURS).plus(30, ChronoUnit.MINUTES));

        recuperador.reencolarPerdidos();

        assertThat(cola.puntaje(reserva.getId())).isLessThan((double) Instant.now().toEpochMilli());
    }

    private static Instant dentroDe(long horas) {
        return Instant.now().plus(horas, ChronoUnit.HOURS);
    }

    private Reserva crearReserva(Instant inicio) {
        Usuario cliente = usuarios.save(
                new Usuario("c-" + UUID.randomUUID() + "@correo.test", "!", "Ana", Rol.CLIENTE));
        Negocio negocio = negocios.save(new Negocio("Barber", null, "America/Bogota", cliente.getId()));
        Servicio servicio = servicios.save(new Servicio(negocio.getId(), "Corte", 30, BigDecimal.TEN, true));
        Recurso recurso = recursos.save(new Recurso(negocio.getId(), "Silla 1", true));
        return reservas.save(new Reserva(negocio.getId(), servicio.getId(), recurso.getId(), inicio,
                inicio.plus(30, ChronoUnit.MINUTES), BigDecimal.TEN, cliente.getId()));
    }

}
