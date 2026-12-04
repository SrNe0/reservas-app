package com.reservas.api.reserva;

import com.jayway.jsonpath.JsonPath;
import com.reservas.api.AutenticacionDePrueba;
import com.reservas.api.TestcontainersConfiguration;
import com.reservas.api.auth.JwtService;
import com.reservas.api.horario.Horario;
import com.reservas.api.horario.HorarioRepository;
import com.reservas.api.negocio.Negocio;
import com.reservas.api.negocio.NegocioRepository;
import com.reservas.api.recurso.Recurso;
import com.reservas.api.recurso.RecursoRepository;
import com.reservas.api.servicio.Servicio;
import com.reservas.api.servicio.ServicioRepository;
import com.reservas.api.usuario.Rol;
import com.reservas.api.usuario.Usuario;
import com.reservas.api.usuario.UsuarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dos clientes con el mismo rol: cada uno solo puede ver y tocar sus reservas. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class AislamientoEntreClientesTests {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JwtService jwt;
    @Autowired
    private UsuarioRepository usuarios;
    @Autowired
    private NegocioRepository negocios;
    @Autowired
    private ServicioRepository servicios;
    @Autowired
    private RecursoRepository recursos;
    @Autowired
    private HorarioRepository horarios;
    @Autowired
    private ReservaRepository reservas;

    private Usuario duenio;
    private Usuario carla;
    private Usuario dario;
    private Negocio negocio;
    private Servicio servicio;
    private Recurso recurso;
    private LocalDate proximoLunes;
    private Instant inicioDeCarla;
    private Reserva reservaDeCarla;

    @BeforeEach
    void unNegocioConUnaReservaDeCarla() {
        duenio = usuario("duenio@ejemplo.com", Rol.NEGOCIO);
        carla = usuario("carla@ejemplo.com", Rol.CLIENTE);
        dario = usuario("dario@ejemplo.com", Rol.CLIENTE);
        negocio = negocios.saveAndFlush(new Negocio("Barbería", null, "UTC", duenio.getId()));
        servicio = servicios.saveAndFlush(new Servicio(negocio.getId(), "Corte", 60, BigDecimal.TEN, true));
        recurso = recursos.saveAndFlush(new Recurso(negocio.getId(), "Silla", true));
        // Próximo lunes: siempre a más de 2 h de antelación y dentro de la ventana de 60 días
        proximoLunes = LocalDate.now(ZoneOffset.UTC).with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        horarios.saveAndFlush(new Horario(negocio.getId(), (short) 1, LocalTime.of(9, 0), LocalTime.of(18, 0)));
        inicioDeCarla = proximoLunes.atTime(10, 0).toInstant(ZoneOffset.UTC);
        reservaDeCarla = reservas.saveAndFlush(new Reserva(negocio.getId(), servicio.getId(), recurso.getId(),
                inicioDeCarla, inicioDeCarla.plusSeconds(3600),
                servicio.getPrecio(), carla.getId()));
    }

    @Test
    void elClienteVeSuPropiaReserva() throws Exception {
        obtener(carla).andExpect(status().isOk());
    }

    @Test
    void otroClienteNoPuedeVerCancelarNiReprogramarLaReservaDeCarla() throws Exception {
        obtener(dario).andExpect(status().isNotFound());
        cancelar(dario).andExpect(status().isNotFound());
        reprogramar(dario).andExpect(status().isNotFound());

        Reserva enBase = reservas.findById(reservaDeCarla.getId()).orElseThrow();
        assertThat(enBase.getEstado()).isEqualTo(EstadoReserva.CONFIRMADA);
        assertThat(enBase.getInicio()).isEqualTo(inicioDeCarla);
    }

    @Test
    void elClientePuedeReprogramarYCancelarSuPropiaReserva() throws Exception {
        Instant nuevoInicio = proximoLunes.atTime(14, 0).toInstant(ZoneOffset.UTC);

        reprogramar(carla)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inicio").value(nuevoInicio.toString()));

        cancelar(carla)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CANCELADA"));
    }

    @Test
    void elDuenioDelNegocioPuedeVerReprogramarYCancelarLaReserva() throws Exception {
        obtener(duenio).andExpect(status().isOk());
        reprogramar(duenio).andExpect(status().isOk());
        cancelar(duenio)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CANCELADA"));
    }

    @Test
    void unAdminPuedeVerReprogramarYCancelarCualquierReserva() throws Exception {
        Usuario admin = usuario("admin@ejemplo.com", Rol.ADMIN);

        obtener(admin).andExpect(status().isOk());
        reprogramar(admin).andExpect(status().isOk());
        cancelar(admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CANCELADA"));
    }

    @Test
    void elDuenioDeOtroNegocioNoPuedeVerCancelarNiReprogramarLaReserva() throws Exception {
        Usuario otroDuenio = usuario("otro-duenio@ejemplo.com", Rol.NEGOCIO);
        negocios.saveAndFlush(new Negocio("Otro negocio", null, "UTC", otroDuenio.getId()));

        obtener(otroDuenio).andExpect(status().isNotFound());
        cancelar(otroDuenio).andExpect(status().isNotFound());
        reprogramar(otroDuenio).andExpect(status().isNotFound());
    }

    @Test
    void siLaReservaYaEstaCanceladaOtroClienteRecibe404YNo409() throws Exception {
        cancelar(carla).andExpect(status().isOk());

        cancelar(dario).andExpect(status().isNotFound());
        reprogramar(dario).andExpect(status().isNotFound());
    }

    @Test
    void unaReservaCreadaConPostQuedaANombreDelUsuarioAutenticado() throws Exception {
        Instant inicio = proximoLunes.atTime(12, 0).toInstant(ZoneOffset.UTC);

        String cuerpo = mockMvc.perform(post("/negocios/" + negocio.getId() + "/reservas")
                        .header(HttpHeaders.AUTHORIZATION, bearer(dario))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "servicioId": %d,
                                    "recursoId": %d,
                                    "inicio": "%s"
                                }
                                """.formatted(servicio.getId(), recurso.getId(), inicio)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        Number id = JsonPath.read(cuerpo, "$.id");
        Reserva creada = reservas.findById(id.longValue()).orElseThrow();
        assertThat(creada.getClienteId()).isEqualTo(dario.getId());

        String rutaDeDario = "/negocios/" + negocio.getId() + "/reservas/" + creada.getId();
        mockMvc.perform(get(rutaDeDario).header(HttpHeaders.AUTHORIZATION, bearer(dario)))
                .andExpect(status().isOk());
        mockMvc.perform(get(rutaDeDario).header(HttpHeaders.AUTHORIZATION, bearer(carla)))
                .andExpect(status().isNotFound());
    }

    private ResultActions obtener(Usuario quien) throws Exception {
        return mockMvc.perform(get(ruta()).header(HttpHeaders.AUTHORIZATION, bearer(quien)));
    }

    private ResultActions cancelar(Usuario quien) throws Exception {
        return mockMvc.perform(post(ruta() + "/cancelar").header(HttpHeaders.AUTHORIZATION, bearer(quien)));
    }

    private ResultActions reprogramar(Usuario quien) throws Exception {
        Instant destino = proximoLunes.atTime(14, 0).toInstant(ZoneOffset.UTC);
        return mockMvc.perform(post(ruta() + "/reprogramar")
                .header(HttpHeaders.AUTHORIZATION, bearer(quien))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"inicio\":\"" + destino + "\"}"));
    }

    private String ruta() {
        return "/negocios/" + negocio.getId() + "/reservas/" + reservaDeCarla.getId();
    }

    private String bearer(Usuario usuario) {
        return AutenticacionDePrueba.bearer(jwt, usuario);
    }

    private Usuario usuario(String email, Rol rol) {
        return usuarios.saveAndFlush(new Usuario(email, "hash", "Prueba", rol));
    }

}
