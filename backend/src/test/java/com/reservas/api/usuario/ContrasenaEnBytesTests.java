package com.reservas.api.usuario;

import com.reservas.api.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** El máximo de la contraseña se mide en bytes UTF-8, que es lo que admite BCrypt. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class ContrasenaEnBytesTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void treintaYSeisEniesSon72BytesYSeAdmiten() throws Exception {
        registrar("ene@ejemplo.com", "ñ".repeat(36)).andExpect(status().isCreated());
    }

    @Test
    void caracteresDeUnByteAdmiten72YRechazan73() throws Exception {
        registrar("ascii72@ejemplo.com", "a".repeat(72)).andExpect(status().isCreated());
        registrar("ascii73@ejemplo.com", "a".repeat(73)).andExpect(status().isBadRequest());
    }

    @Test
    void caracteresDeVariosBytesRechazan73ConProblemDetailSinFiltrarLaContrasena() throws Exception {
        // 36 «ñ» (72 bytes) + 1 «a» (1 byte) = 73 bytes en UTF-8 con solo 37 caracteres
        String setentaYTresBytes = "ñ".repeat(36) + "a";

        registrar("ene73@ejemplo.com", setentaYTresBytes)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errores[0].campo").value("password"))
                .andExpect(content().string(not(containsString(setentaYTresBytes))));
    }

    @Test
    void emojisQueSuperan72BytesDevuelven400YNo500() throws Exception {
        // Cada emoji ocupa 4 bytes en UTF-8: 18 son 72 bytes (pasan) y 19 son 76 bytes (antes daba 500)
        registrar("emoji72@ejemplo.com", "🔒".repeat(18)).andExpect(status().isCreated());
        registrar("emoji76@ejemplo.com", "🔒".repeat(19))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void enElLoginLaCuentaDe36EniesYaNoEntraEnviando40() throws Exception {
        registrar("truncado@ejemplo.com", "ñ".repeat(36)).andExpect(status().isCreated());

        login("truncado@ejemplo.com", "ñ".repeat(36)).andExpect(status().isOk());
        login("truncado@ejemplo.com", "ñ".repeat(40)).andExpect(status().isBadRequest());
    }

    @Test
    void enElLoginUnaContrasenaDemasiadoLargaRespondeIgualExistaONoElEmail() throws Exception {
        registrar("existe@ejemplo.com", "claveSegura123").andExpect(status().isCreated());
        String demasiadoLarga = "ñ".repeat(40);

        String conCuenta = login("existe@ejemplo.com", demasiadoLarga)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().string(not(containsString(demasiadoLarga))))
                .andReturn().getResponse().getContentAsString();
        String sinCuenta = login("noexiste@ejemplo.com", demasiadoLarga)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn().getResponse().getContentAsString();

        // peticionId es distinto en cada petición y no depende de la cuenta
        assertThat(sinPeticionId(conCuenta)).isEqualTo(sinPeticionId(sinCuenta));
    }

    private ResultActions registrar(String email, String password) throws Exception {
        return enviar("/auth/registro",
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"nombre\":\"Prueba\"}");
    }

    private static String sinPeticionId(String json) {
        return json.replaceAll("\"peticionId\":\"[^\"]*\"", "");
    }

    private ResultActions login(String email, String password) throws Exception {
        return enviar("/auth/login", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private ResultActions enviar(String ruta, String cuerpo) throws Exception {
        return mockMvc.perform(post(ruta)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo.getBytes(StandardCharsets.UTF_8)));
    }

}
