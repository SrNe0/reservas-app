package com.reservas.api.limite;

import com.reservas.api.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.net.URI;
import java.time.Duration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cada prueba usa su propia IP, porque los cubos viven mientras dure el contexto de Spring. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, LimiteDePeticionesTests.RelojConfig.class})
@TestPropertySource(properties = {
        "app.limite.credenciales-por-minuto=3",
        "app.limite.renovacion-por-minuto=4",
        "app.limite.general-por-minuto=5"
})
class LimiteDePeticionesTests {

    @TestConfiguration
    static class RelojConfig {

        @Bean
        @Primary
        RelojMovible relojMovible() {
            return new RelojMovible();
        }

    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RelojMovible reloj;

    @Test
    void alSuperarElLimiteDeLoginResponde429ConRetryAfter() throws Exception {
        agotarLogin("10.0.0.1");

        login("10.0.0.1")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "20"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    @Test
    void pasadoElTiempoIndicadoSeVuelveAAdmitir() throws Exception {
        agotarLogin("10.0.0.2");

        reloj.avanzar(Duration.ofSeconds(20));

        login("10.0.0.2").andExpect(status().isUnauthorized());
        login("10.0.0.2").andExpect(status().isTooManyRequests());
    }

    @Test
    void cadaIpTieneSuCupo() throws Exception {
        agotarLogin("10.0.0.3");

        login("10.0.0.4").andExpect(status().isUnauthorized());
    }

    @Test
    void elRegistroComparteElCupoDelLogin() throws Exception {
        agotarLogin("10.0.0.5");

        enviar("10.0.0.5", post("/auth/registro").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void conElCupoDeLoginAgotadoLaRenovacionSigueAdmitida() throws Exception {
        agotarLogin("10.0.0.10");

        renovar("10.0.0.10").andExpect(status().isBadRequest());
    }

    @Test
    void laRenovacionTieneSuPropioLimiteYResponde429AlSuperarlo() throws Exception {
        agotarRenovacion("10.0.0.11");

        renovar("10.0.0.11")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "15"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void conElCupoDeRenovacionAgotadoElLoginSigueAdmitido() throws Exception {
        agotarRenovacion("10.0.0.12");

        login("10.0.0.12").andExpect(status().isUnauthorized());
    }

    @Test
    void agotarLaRenovacionNoGastaDelCupoGeneral() throws Exception {
        agotarRenovacion("10.0.0.13");

        for (int i = 0; i < 5; i++) {
            enviar("10.0.0.13", get("/negocios")).andExpect(status().isOk());
        }
        enviar("10.0.0.13", get("/negocios")).andExpect(status().isTooManyRequests());
    }

    @Test
    void sinDireccionDeOrigenSeLimitaIgualEnUnCupoComun() throws Exception {
        agotarLogin(null);

        login(null).andExpect(status().isTooManyRequests());
    }

    @Test
    void unaRutaCodificadaNoEsquivaElCupoDeLogin() throws Exception {
        agotarLogin("10.0.0.6");

        enviar("10.0.0.6", post(URI.create("/auth/%6Cogin")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void inventarXForwardedForNoDaUnCupoNuevo() throws Exception {
        agotarLogin("10.0.0.7");

        enviar("10.0.0.7", peticionDeLogin().header("X-Forwarded-For", "203.0.113.9"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void elRestoDeLaApiTieneUnCupoMasAmplioEIndependiente() throws Exception {
        agotarLogin("10.0.0.8");

        for (int i = 0; i < 5; i++) {
            enviar("10.0.0.8", get("/negocios")).andExpect(status().isOk());
        }
        enviar("10.0.0.8", get("/negocios")).andExpect(status().isTooManyRequests());
    }

    @Test
    void elHealthCheckNoSeLimita() throws Exception {
        for (int i = 0; i < 20; i++) {
            enviar("10.0.0.9", get("/actuator/health")).andExpect(status().isOk());
        }
    }

    // Credenciales que no existen: cada intento que pasa el filtro responde 401
    private void agotarLogin(String ip) throws Exception {
        for (int i = 0; i < 3; i++) {
            login(ip).andExpect(status().isUnauthorized());
        }
    }

    // Cuerpo vacío: cada renovación que pasa el filtro responde 400
    private void agotarRenovacion(String ip) throws Exception {
        for (int i = 0; i < 4; i++) {
            renovar(ip).andExpect(status().isBadRequest());
        }
    }

    private ResultActions login(String ip) throws Exception {
        return enviar(ip, peticionDeLogin());
    }

    private ResultActions renovar(String ip) throws Exception {
        return enviar(ip, post("/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    private static MockHttpServletRequestBuilder peticionDeLogin() {
        return post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"nadie@ejemplo.com\",\"password\":\"claveCualquiera123\"}");
    }

    private ResultActions enviar(String ip, MockHttpServletRequestBuilder peticion) throws Exception {
        return mockMvc.perform(peticion.with(solicitud -> {
            solicitud.setRemoteAddr(ip);
            return solicitud;
        }));
    }

}
