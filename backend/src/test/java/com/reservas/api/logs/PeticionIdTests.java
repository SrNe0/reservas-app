package com.reservas.api.logs;

import com.reservas.api.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

    @ParameterizedTest
    @ValueSource(strings = {
            "5f1c0d2e-9a7b-4c3e-8b21-0a6d4e9f1c77",
            "cliente-42",
            "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01"
    })
    void unIdentificadorValidoDelClienteSeConserva(String enviado) throws Exception {
        var respuesta = mockMvc.perform(get("/negocios").header(PeticionIdFilter.CABECERA, enviado))
                .andReturn().getResponse();

        assertThat(respuesta.getHeader(PeticionIdFilter.CABECERA)).isEqualTo(enviado);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "falso\nINFO usuario administrador autenticado",
            "falso\r\nINFO otra linea",
            "con espacios",
            "comillas\"y{llaves}",
            "ñandú-ünico"
    })
    void unIdentificadorConCaracteresPeligrososSeSustituye(String enviado) throws Exception {
        var respuesta = mockMvc.perform(get("/negocios").header(PeticionIdFilter.CABECERA, enviado))
                .andReturn().getResponse();

        assertThat(respuesta.getStatus()).isEqualTo(200);
        assertThat(respuesta.getHeader(PeticionIdFilter.CABECERA))
                .isNotEqualTo(enviado)
                .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    @Test
    void unIdentificadorDeLaLongitudMaximaSeConservaYUnoMasLargoSeSustituye() throws Exception {
        String justo = "a".repeat(PeticionIdFilter.LONGITUD_MAXIMA);
        String largo = "a".repeat(PeticionIdFilter.LONGITUD_MAXIMA + 1);

        var conservado = mockMvc.perform(get("/negocios").header(PeticionIdFilter.CABECERA, justo))
                .andReturn().getResponse();
        var sustituido = mockMvc.perform(get("/negocios").header(PeticionIdFilter.CABECERA, largo))
                .andReturn().getResponse();

        assertThat(conservado.getHeader(PeticionIdFilter.CABECERA)).isEqualTo(justo);
        assertThat(sustituido.getHeader(PeticionIdFilter.CABECERA)).isNotEqualTo(largo).hasSize(36);
    }

    @Test
    void unIdentificadorVacioSeSustituyeSinRechazarLaPeticion() throws Exception {
        var respuesta = mockMvc.perform(get("/negocios").header(PeticionIdFilter.CABECERA, ""))
                .andReturn().getResponse();

        assertThat(respuesta.getStatus()).isEqualTo(200);
        assertThat(respuesta.getHeader(PeticionIdFilter.CABECERA)).hasSize(36);
    }

}
