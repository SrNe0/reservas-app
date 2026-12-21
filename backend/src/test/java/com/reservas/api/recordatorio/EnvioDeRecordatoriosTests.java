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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Envío de verdad contra un Mailpit en contenedor; se comprueba lo que recibió por su API HTTP
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class EnvioDeRecordatoriosTests {

    static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.27")
            .withExposedPorts(1025, 8025)
            .waitingFor(Wait.forHttp("/readyz").forPort(8025));

    static {
        MAILPIT.start();
    }

    @DynamicPropertySource
    static void servidorDeCorreo(DynamicPropertyRegistry propiedades) {
        propiedades.add("spring.mail.host", MAILPIT::getHost);
        propiedades.add("spring.mail.port", () -> MAILPIT.getMappedPort(1025));
    }

    @Autowired EnvioDeRecordatorios envio;
    @Autowired UsuarioRepository usuarios;
    @Autowired NegocioRepository negocios;
    @Autowired ServicioRepository servicios;
    @Autowired RecursoRepository recursos;
    @Autowired ReservaRepository reservas;

    @BeforeEach
    void vaciarBuzon() throws Exception {
        mailpit("DELETE");
    }

    @Test
    void enviaElCorreoAlCliente() throws Exception {
        String email = "cliente-" + UUID.randomUUID() + "@correo.test";
        Reserva reserva = crearReserva(email, dentroDe(20));

        assertThat(envio.enviar(reserva.getId())).isEqualTo(ResultadoDeEnvio.ENVIADO);

        assertThat(mailpit("GET")).contains("\"total\":1", email, "Recordatorio: tu reserva en Barber");
        assertThat(reservas.findById(reserva.getId()).orElseThrow().getRecordatorioEnviadoEn()).isNotNull();
    }

    @Test
    void noEnviaDosVecesElMismoRecordatorio() throws Exception {
        Reserva reserva = crearReserva("c-" + UUID.randomUUID() + "@correo.test", dentroDe(20));

        assertThat(envio.enviar(reserva.getId())).isEqualTo(ResultadoDeEnvio.ENVIADO);
        assertThat(envio.enviar(reserva.getId())).isEqualTo(ResultadoDeEnvio.NO_APLICA);

        assertThat(mailpit("GET")).contains("\"total\":1");
    }

    @Test
    void noAdelantaElAvisoSiTodaviaFaltaMasDeUnDia() throws Exception {
        Reserva reserva = crearReserva("c-" + UUID.randomUUID() + "@correo.test", dentroDe(48));

        assertThat(envio.enviar(reserva.getId())).isEqualTo(ResultadoDeEnvio.ANTICIPADO);
        assertThat(mailpit("GET")).contains("\"total\":0");
    }

    @Test
    void noEnviaSiLaReservaEstaCancelada() throws Exception {
        Reserva reserva = crearReserva("c-" + UUID.randomUUID() + "@correo.test", dentroDe(20));
        reserva.cancelar();
        reservas.save(reserva);

        assertThat(envio.enviar(reserva.getId())).isEqualTo(ResultadoDeEnvio.NO_APLICA);
        assertThat(mailpit("GET")).contains("\"total\":0");
    }

    @Test
    void noEnviaSiLaReservaYaEmpezo() throws Exception {
        Reserva reserva = crearReserva("c-" + UUID.randomUUID() + "@correo.test", dentroDe(-1));

        assertThat(envio.enviar(reserva.getId())).isEqualTo(ResultadoDeEnvio.NO_APLICA);
        assertThat(mailpit("GET")).contains("\"total\":0");
    }

    @Test
    void noEnviaSiElClienteNoTieneCorreoNiSiLaReservaNoExiste() throws Exception {
        Reserva reserva = crearReserva("sin-correo-" + UUID.randomUUID(), dentroDe(20));

        assertThat(envio.enviar(reserva.getId())).isEqualTo(ResultadoDeEnvio.NO_APLICA);
        assertThat(envio.enviar(Long.MAX_VALUE)).isEqualTo(ResultadoDeEnvio.NO_APLICA);
        assertThat(mailpit("GET")).contains("\"total\":0");
    }

    private static Instant dentroDe(long horas) {
        return Instant.now().plus(horas, ChronoUnit.HOURS);
    }

    private Reserva crearReserva(String email, Instant inicio) {
        Usuario cliente = usuarios.save(new Usuario(email, "!", "Ana", Rol.CLIENTE));
        Negocio negocio = negocios.save(new Negocio("Barber", null, "America/Bogota", cliente.getId()));
        Servicio servicio = servicios.save(
                new Servicio(negocio.getId(), "Corte", 30, BigDecimal.TEN, true));
        Recurso recurso = recursos.save(new Recurso(negocio.getId(), "Silla 1", true));
        return reservas.save(new Reserva(negocio.getId(), servicio.getId(), recurso.getId(), inicio,
                inicio.plus(30, ChronoUnit.MINUTES), BigDecimal.TEN, cliente.getId()));
    }

    private static String mailpit(String metodo) throws IOException, InterruptedException {
        URI uri = URI.create("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025)
                + "/api/v1/messages");
        HttpRequest peticion = HttpRequest.newBuilder(uri)
                .method(metodo, HttpRequest.BodyPublishers.noBody())
                .build();
        try (HttpClient cliente = HttpClient.newHttpClient()) {
            return cliente.send(peticion, HttpResponse.BodyHandlers.ofString()).body();
        }
    }

}
