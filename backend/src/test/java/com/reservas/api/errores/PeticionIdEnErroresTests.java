package com.reservas.api.errores;

import com.jayway.jsonpath.JsonPath;
import com.reservas.api.AutenticacionDePrueba;
import com.reservas.api.TestcontainersConfiguration;
import com.reservas.api.auth.JwtService;
import com.reservas.api.logs.PeticionIdFilter;
import com.reservas.api.usuario.Rol;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** El mismo identificador va en la cabecera y en el cuerpo de cada error, venga de donde venga. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PeticionIdEnErroresTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwt;

    @Test
    void unErrorDeValidacion400LlevaElIdentificador() throws Exception {
        verificar(post("/negocios")
                .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, Rol.ADMIN))
                .contentType(MediaType.APPLICATION_JSON).content("{}"), 400);
    }

    @Test
    void unNoAutenticado401LlevaElIdentificador() throws Exception {
        verificar(get("/reservas"), 401);
    }

    @Test
    void unSinPermiso403LlevaElIdentificador() throws Exception {
        verificar(post("/negocios")
                .header(HttpHeaders.AUTHORIZATION, AutenticacionDePrueba.bearer(jwt, Rol.CLIENTE))
                .contentType(MediaType.APPLICATION_JSON).content("{}"), 403);
    }

    @Test
    void unRecursoInexistente404LlevaElIdentificador() throws Exception {
        verificar(get("/negocios/999999999"), 404);
    }

    @Test
    void elIdentificadorEnviadoPorElClienteTambienSeCopiaAlCuerpo() throws Exception {
        MockHttpServletResponse respuesta = mockMvc.perform(get("/reservas")
                .header(PeticionIdFilter.CABECERA, "cliente-42")).andReturn().getResponse();

        assertThat(JsonPath.<String>read(respuesta.getContentAsString(), "$.peticionId")).isEqualTo("cliente-42");
    }

    private void verificar(MockHttpServletRequestBuilder peticion, int estado) throws Exception {
        MockHttpServletResponse respuesta = mockMvc.perform(peticion).andReturn().getResponse();

        assertThat(respuesta.getStatus()).isEqualTo(estado);
        String enCabecera = respuesta.getHeader(PeticionIdFilter.CABECERA);
        assertThat(enCabecera).isNotBlank();
        assertThat(JsonPath.<String>read(respuesta.getContentAsString(), "$.peticionId")).isEqualTo(enCabecera);
    }

}
