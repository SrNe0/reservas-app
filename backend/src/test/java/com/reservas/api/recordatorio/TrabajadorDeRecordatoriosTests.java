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
import org.springframework.mail.javamail.JavaMailSenderImpl;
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

// El trabajador completo: cola de Redis, base de datos y un Mailpit real
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TrabajadorDeRecordatoriosTests {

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

    @Autowired TrabajadorDeRecordatorios trabajador;
    @Autowired ColaDeRecordatorios cola;
    @Autowired StringRedisTemplate redis;
    @Autowired JavaMailSenderImpl correo;
    @Autowired UsuarioRepository usuarios;
    @Autowired NegocioRepository negocios;
    @Autowired ServicioRepository servicios;
    @Autowired RecursoRepository recursos;
    @Autowired ReservaRepository reservas;

    @BeforeEach
    void limpiar() throws Exception {
        redis.delete(ColaDeRecordatorios.CLAVE);
        mailpit("DELETE");
    }

    @Test
    void enviaLosAvisosVencidosYLosSacaDeLaCola() throws Exception {
        Reserva reserva = crearReserva(dentroDe(20));
        vencida(reserva);

        trabajador.procesarVencidas();

        assertThat(mailpit("GET")).contains("\"total\":1");
        assertThat(cola.tamano()).isZero();
        assertThat(reservas.findById(reserva.getId()).orElseThrow().getRecordatorioEnviadoEn()).isNotNull();
    }

    @Test
    void unaReservaCanceladaSeDescartaSinEnviarNada() throws Exception {
        Reserva reserva = crearReserva(dentroDe(20));
        reserva.cancelar();
        reservas.save(reserva);
        vencida(reserva);

        trabajador.procesarVencidas();

        assertThat(mailpit("GET")).contains("\"total\":0");
        assertThat(cola.tamano()).isZero();
    }

    @Test
    void unaTareaConLaHoraViejaSeRecolocaSinEnviar() throws Exception {
        // La reserva se reprogramó para dentro de 3 días pero la tarea seguía con la hora anterior
        Reserva reserva = crearReserva(dentroDe(72));
        vencida(reserva);

        trabajador.procesarVencidas();

        assertThat(mailpit("GET")).contains("\"total\":0");
        assertThat(cola.puntaje(reserva.getId()))
                .isEqualTo((double) reserva.getInicio().minus(24, ChronoUnit.HOURS).toEpochMilli());
    }

    @Test
    void siElCorreoFallaLaTareaSigueEnLaColaArrendadaYSinMarcar() throws Exception {
        Reserva reserva = crearReserva(dentroDe(20));
        vencida(reserva);
        int puertoReal = correo.getPort();
        correo.setPort(1); // nadie escucha ahí
        try {
            trabajador.procesarVencidas();
        } finally {
            correo.setPort(puertoReal);
        }

        assertThat(cola.puntaje(reserva.getId())).isGreaterThan((double) Instant.now().toEpochMilli());
        assertThat(reservas.findById(reserva.getId()).orElseThrow().getRecordatorioEnviadoEn()).isNull();

        // Pasado el arrendamiento reaparecería; aquí se adelanta a mano y se comprueba el reintento
        vencida(reserva);
        trabajador.procesarVencidas();
        assertThat(mailpit("GET")).contains("\"total\":1");
    }

    private void vencida(Reserva reserva) {
        redis.opsForZSet().add(ColaDeRecordatorios.CLAVE, reserva.getId().toString(),
                Instant.now().minusSeconds(60).toEpochMilli());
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

    private static String mailpit(String metodo) throws IOException, InterruptedException {
        URI uri = URI.create("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025)
                + "/api/v1/messages");
        HttpRequest peticion = HttpRequest.newBuilder(uri)
                .method(metodo, HttpRequest.BodyPublishers.noBody()).build();
        try (HttpClient http = HttpClient.newHttpClient()) {
            return http.send(peticion, HttpResponse.BodyHandlers.ofString()).body();
        }
    }

}
