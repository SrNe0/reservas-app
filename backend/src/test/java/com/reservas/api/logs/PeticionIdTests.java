package com.reservas.api.logs;

import com.reservas.api.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PeticionIdTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void cadaRespuestaTrae_unIdentificadorGenerado() throws Exception {
        String primero = mockMvc.perform(get("/negocios")).andReturn().getResponse()
                .getHeader(PeticionIdFilter.CABECERA);
        String segundo = mockMvc.perform(get("/negocios")).andReturn().getResponse()
                .getHeader(PeticionIdFilter.CABECERA);

        assertThat(primero).isNotBlank();
        assertThat(segundo).isNotBlank().isNotEqualTo(primero);
    }

    @Test
    void elIdentificadorTambienLlegaEnUnaRespuesta401() throws Exception {
        // Sin token, el 401 sale de la cadena de seguridad: el filtro tiene que estar delante
        var respuesta = mockMvc.perform(get("/reservas")).andReturn().getResponse();

        assertThat(respuesta.getStatus()).isEqualTo(401);
        assertThat(respuesta.getHeader(PeticionIdFilter.CABECERA)).isNotBlank();
    }

    @Test
    void alTerminarLaPeticion_elHiloNoConservaElIdentificador() throws Exception {
        mockMvc.perform(get("/negocios"));

        assertThat(MDC.get(PeticionIdFilter.CLAVE_MDC)).isNull();
    }

}
