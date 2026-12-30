package com.reservas.api.errores;

import com.jayway.jsonpath.JsonPath;
import com.reservas.api.TestcontainersConfiguration;
import com.reservas.api.logs.PeticionIdFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Aparte del resto porque cambia el cupo de credenciales de todo el contexto. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "app.limite.credenciales-por-minuto=1")
class PeticionIdEn429Tests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void unaPeticionLimitada429LlevaElIdentificador() throws Exception {
        String cuerpo = "{\"email\":\"nadie@ejemplo.com\",\"password\":\"incorrecta12345\"}";
        // Una IP propia de la prueba: el cupo se cuenta por origen y vive en Redis
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(cuerpo)
                .with(r -> { r.setRemoteAddr("203.0.113.77"); return r; }));

        MockHttpServletResponse respuesta = mockMvc.perform(post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)
                .with(r -> { r.setRemoteAddr("203.0.113.77"); return r; })).andReturn().getResponse();

        assertThat(respuesta.getStatus()).isEqualTo(429);
        String enCabecera = respuesta.getHeader(PeticionIdFilter.CABECERA);
        assertThat(enCabecera).isNotBlank();
        assertThat(JsonPath.<String>read(respuesta.getContentAsString(), "$.peticionId")).isEqualTo(enCabecera);
    }

}
