package com.reservas.api.auth;

import com.reservas.api.usuario.Usuario;
import com.reservas.api.usuario.UsuarioRepository;
import com.reservas.api.AutenticacionDePrueba;
import com.reservas.api.TestcontainersConfiguration;
import com.reservas.api.usuario.Rol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Qué puede hacer cada quien. Aquí NO se importa AutenticacionDePrueba.ComoAdmin: cada petición pone
 * (o no) su propia cabecera.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class PermisosPorRolTests {

    private static final String NEGOCIO_VALIDO = """
            {
                "nombre": "Barbería Central",
                "zonaHoraria": "America/Bogota"
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwt;

    @Autowired
    private UsuarioRepository usuarios;

    @Test
    void crearNegocioSinTokenResponde401ConProblemDetailYCabeceraBearer() throws Exception {
        mockMvc.perform(post("/negocios")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(NEGOCIO_VALIDO))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void crearNegocioComoClienteResponde403EnProblemDetail() throws Exception {
        mockMvc.perform(post("/negocios")
                        .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, Rol.CLIENTE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(NEGOCIO_VALIDO))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403));
    }

    @ParameterizedTest
    @EnumSource(value = Rol.class, names = {"NEGOCIO", "ADMIN"})
    void crearNegocioComoNegocioOAdminResponde201(Rol rol) throws Exception {
        Usuario usuario = usuarios.save(new Usuario("crea@ejemplo.com", "hash", "Crea", rol));

        mockMvc.perform(post("/negocios")
                        .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, usuario))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(NEGOCIO_VALIDO))
                .andExpect(status().isCreated());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/negocios",
            "/negocios/1",
            "/negocios/1/servicios",
            "/negocios/1/servicios/1",
            "/negocios/1/recursos",
            "/negocios/1/recursos/1",
            "/negocios/1/horarios",
            "/negocios/1/horarios/1",
            "/negocios/1/recursos/1/disponibilidad?servicioId=1&fecha=2026-12-10"
    })
    void lasConsultasDeCatalogoYDisponibilidadSonPublicas(String ruta) throws Exception {
        mockMvc.perform(get(ruta))
                .andExpect(status().is(allOf(not(401), not(403))));
    }

    @Test
    void listarReservasDeUnNegocioExigeRolNegocioOAdmin() throws Exception {
        mockMvc.perform(get("/negocios/1/reservas"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/negocios/1/reservas")
                        .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, Rol.CLIENTE)))
                .andExpect(status().isForbidden());

        mockMvc.perform(head("/negocios/1/reservas")
                        .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, Rol.CLIENTE)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/negocios/1/reservas")
                        .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, Rol.NEGOCIO)))
                .andExpect(status().is(allOf(not(401), not(403))));

        mockMvc.perform(get("/negocios/1/reservas")
                        .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, Rol.ADMIN)))
                .andExpect(status().is(allOf(not(401), not(403))));
    }

    @ParameterizedTest
    @CsvSource({
            "POST, /negocios/1/reservas",
            "GET, /negocios/1/reservas/1",
            "POST, /negocios/1/reservas/1/cancelar",
            "POST, /negocios/1/reservas/1/reprogramar"
    })
    void operarSobreReservasExigeAutenticacionYPermiteCliente(String metodo, String ruta) throws Exception {
        mockMvc.perform(peticion(metodo, ruta))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(peticion(metodo, ruta)
                        .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, Rol.CLIENTE)))
                .andExpect(status().is(allOf(not(401), not(403))));
    }

    @ParameterizedTest
    @CsvSource({
            "PUT, /negocios/1",
            "DELETE, /negocios/1",
            "POST, /negocios/1/servicios",
            "PUT, /negocios/1/servicios/1",
            "DELETE, /negocios/1/servicios/1",
            "POST, /negocios/1/recursos",
            "PUT, /negocios/1/recursos/1",
            "DELETE, /negocios/1/recursos/1",
            "POST, /negocios/1/horarios",
            "PUT, /negocios/1/horarios/1",
            "DELETE, /negocios/1/horarios/1"
    })
    void clienteNoPuedeModificarCatalogoNiHorarios(String metodo, String ruta) throws Exception {
        mockMvc.perform(peticion(metodo, ruta)
                        .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, Rol.CLIENTE)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void unTokenManipuladoEnRutaProtegidaResponde401() throws Exception {
        String tokenManipulado = AutenticacionDePrueba.bearer(jwt, Rol.ADMIN) + "x";

        mockMvc.perform(post("/negocios")
                        .header(HttpHeaders.AUTHORIZATION, tokenManipulado)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(NEGOCIO_VALIDO))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/v3/api-docs", "/swagger-ui/index.html"})
    void saludYDocumentacionOpenApiSonPublicas(String ruta) throws Exception {
        mockMvc.perform(get(ruta))
                .andExpect(status().isOk());
    }

    @Test
    void unaRutaNoListadaSinTokenResponde401PorDefecto() throws Exception {
        mockMvc.perform(get("/ruta-no-listada"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    private static MockHttpServletRequestBuilder peticion(String metodo, String ruta) {
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(metodo), ruta);
        if ("POST".equals(metodo) || "PUT".equals(metodo)) {
            builder.contentType(MediaType.APPLICATION_JSON).content("{}");
        }
        return builder;
    }

}
