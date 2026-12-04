package com.reservas.api.negocio;

import com.reservas.api.AutenticacionDePrueba;
import com.reservas.api.TestcontainersConfiguration;
import com.reservas.api.auth.JwtService;
import com.reservas.api.horario.Horario;
import com.reservas.api.horario.HorarioRepository;
import com.reservas.api.recurso.Recurso;
import com.reservas.api.recurso.RecursoRepository;
import com.reservas.api.servicio.Servicio;
import com.reservas.api.servicio.ServicioRepository;
import com.reservas.api.usuario.Rol;
import com.reservas.api.usuario.Usuario;
import com.reservas.api.usuario.UsuarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dos dueños con el mismo rol: cada uno solo puede gestionar lo suyo. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class AislamientoEntreDuenosTests {

    private static final String NEGOCIO = "{\"nombre\":\"Cambiado\",\"zonaHoraria\":\"UTC\"}";
    private static final String SERVICIO = "{\"nombre\":\"Cambiado\",\"duracionMin\":30,\"precio\":1,\"activo\":true}";
    private static final String RECURSO = "{\"nombre\":\"Cambiado\",\"activo\":true}";
    private static final String HORARIO = "{\"diaSemana\":2,\"horaApertura\":\"09:00\",\"horaCierre\":\"12:00\"}";

    /** Todo lo que exige ser dueño del negocio, con el estado que recibe quien sí puede. */
    enum Operacion {
        EDITAR_NEGOCIO(HttpMethod.PUT, "", NEGOCIO, 200),
        BORRAR_NEGOCIO_CON_DATOS(HttpMethod.DELETE, "", null, 409),
        CREAR_SERVICIO(HttpMethod.POST, "/servicios", SERVICIO, 201),
        EDITAR_SERVICIO(HttpMethod.PUT, "/servicios/{servicio}", SERVICIO, 200),
        BORRAR_SERVICIO(HttpMethod.DELETE, "/servicios/{servicio}", null, 204),
        CREAR_RECURSO(HttpMethod.POST, "/recursos", RECURSO, 201),
        EDITAR_RECURSO(HttpMethod.PUT, "/recursos/{recurso}", RECURSO, 200),
        BORRAR_RECURSO(HttpMethod.DELETE, "/recursos/{recurso}", null, 204),
        CREAR_HORARIO(HttpMethod.POST, "/horarios", HORARIO, 201),
        EDITAR_HORARIO(HttpMethod.PUT, "/horarios/{horario}", HORARIO, 200),
        BORRAR_HORARIO(HttpMethod.DELETE, "/horarios/{horario}", null, 204),
        LISTAR_RESERVAS(HttpMethod.GET, "/reservas", null, 200);

        private final HttpMethod metodo;
        private final String ruta;
        private final String cuerpo;
        private final int estadoPermitido;

        Operacion(HttpMethod metodo, String ruta, String cuerpo, int estadoPermitido) {
            this.metodo = metodo;
            this.ruta = ruta;
            this.cuerpo = cuerpo;
            this.estadoPermitido = estadoPermitido;
        }
    }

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

    private Usuario ana;
    private Usuario beto;
    private Negocio deAna;
    private Negocio deBeto;
    private Servicio servicioDeAna;
    private Recurso recursoDeAna;
    private Horario horarioDeAna;

    @BeforeEach
    void dosDuenosConSuNegocio() {
        ana = usuario("ana.duena@ejemplo.com", Rol.NEGOCIO);
        beto = usuario("beto.dueno@ejemplo.com", Rol.NEGOCIO);
        deAna = negocios.saveAndFlush(new Negocio("De Ana", null, "UTC", ana.getId()));
        deBeto = negocios.saveAndFlush(new Negocio("De Beto", null, "UTC", beto.getId()));
        servicioDeAna = servicios.saveAndFlush(new Servicio(deAna.getId(), "Corte", 60, BigDecimal.TEN, true));
        recursoDeAna = recursos.saveAndFlush(new Recurso(deAna.getId(), "Silla", true));
        horarioDeAna = horarios.saveAndFlush(
                new Horario(deAna.getId(), (short) 1, LocalTime.of(9, 0), LocalTime.of(18, 0)));
    }

    @ParameterizedTest
    @EnumSource
    void otroDuenoRecibe404(Operacion operacion) throws Exception {
        ejecutar(operacion, beto)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("No existe el negocio " + deAna.getId()));
    }

    @ParameterizedTest
    @EnumSource
    void elPropietarioPuede(Operacion operacion) throws Exception {
        ejecutar(operacion, ana).andExpect(status().is(operacion.estadoPermitido));
    }

    @ParameterizedTest
    @EnumSource
    void unAdminPuedeSobreCualquierNegocio(Operacion operacion) throws Exception {
        ejecutar(operacion, usuario("admin.global@ejemplo.com", Rol.ADMIN))
                .andExpect(status().is(operacion.estadoPermitido));
    }

    @Test
    void usarElNegocioPropioNoDaAccesoALoQueCuelgaDeOtro() throws Exception {
        mockMvc.perform(request(HttpMethod.DELETE,
                        "/negocios/" + deBeto.getId() + "/servicios/" + servicioDeAna.getId())
                        .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, beto)))
                .andExpect(status().isNotFound());

        assertThat(servicios.existsById(servicioDeAna.getId())).isTrue();
    }

    @Test
    void elCatalogoSigueSiendoPublico() throws Exception {
        mockMvc.perform(get("/negocios/" + deAna.getId() + "/servicios"))
                .andExpect(status().isOk());
    }

    @Test
    void quienCreaUnNegocioQuedaComoPropietario() throws Exception {
        mockMvc.perform(request(HttpMethod.POST, "/negocios")
                        .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, beto))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Nuevo de Beto\",\"zonaHoraria\":\"UTC\"}"))
                .andExpect(status().isCreated());

        assertThat(negocios.findAll())
                .filteredOn(n -> n.getNombre().equals("Nuevo de Beto"))
                .extracting(Negocio::getPropietarioId)
                .containsExactly(beto.getId());
    }

    private ResultActions ejecutar(Operacion operacion, Usuario quien) throws Exception {
        String ruta = "/negocios/" + deAna.getId() + operacion.ruta
                .replace("{servicio}", String.valueOf(servicioDeAna.getId()))
                .replace("{recurso}", String.valueOf(recursoDeAna.getId()))
                .replace("{horario}", String.valueOf(horarioDeAna.getId()));
        var peticion = request(operacion.metodo, ruta)
                .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, quien));
        if (operacion.cuerpo != null) {
            peticion.contentType(MediaType.APPLICATION_JSON).content(operacion.cuerpo);
        }
        return mockMvc.perform(peticion);
    }

    private Usuario usuario(String email, Rol rol) {
        return usuarios.saveAndFlush(new Usuario(email, "hash", "Prueba", rol));
    }

}
