package com.reservas.api.limite;

import com.jayway.jsonpath.JsonPath;
import com.reservas.api.TestcontainersConfiguration;
import com.reservas.api.usuario.Rol;
import com.reservas.api.usuario.UsuarioRepository;
import com.reservas.api.usuario.Usuario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sin {@code @Transactional}: el login y la renovación confirman su propia transacción. Cada prueba usa
 * sus propias IP y sesiones, porque los contadores viven en Redis mientras dure el contexto.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, LimitePorIdentidadTests.RelojConfig.class})
@TestPropertySource(properties = {
        "app.limite.login-identidad-por-minuto=3",
        "app.limite.renovacion-identidad-por-minuto=3"
})
class LimitePorIdentidadTests {

    private static final String EMAIL = "identidad@ejemplo.com";
    private static final String OTRO_EMAIL = "otra-identidad@ejemplo.com";
    private static final String PASSWORD = "miPasswordSegura123";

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

    @Autowired
    private UsuarioRepository usuarios;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void crearUsuarios() {
        usuarios.save(new Usuario(EMAIL, passwordEncoder.encode(PASSWORD), "Ana", Rol.CLIENTE));
        usuarios.save(new Usuario(OTRO_EMAIL, passwordEncoder.encode(PASSWORD), "Beto", Rol.CLIENTE));
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM usuario WHERE email IN (?, ?)", EMAIL, OTRO_EMAIL);
    }

    @Test
    void alSuperarElLimiteDeUnaCuentaDesdeUnaIpResponde429ConRetryAfterAunqueLaClaveSeaBuena() throws Exception {
        agotar(EMAIL, "10.1.0.1");

        login(EMAIL, PASSWORD, "10.1.0.1")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "20"));
    }

    @Test
    void losIntentosDeUnAtacanteNoBloqueanLaCuentaDeLaVictimaDesdeOtraIp() throws Exception {
        agotar(EMAIL, "10.2.0.1");

        login(EMAIL, PASSWORD, "10.2.0.2").andExpect(status().isOk());
    }

    @Test
    void lasMayusculasDelCorreoNoDanUnCupoNuevo() throws Exception {
        login("IDENTIDAD@ejemplo.com", "mala", "10.3.0.1").andExpect(status().isUnauthorized());
        login("Identidad@Ejemplo.com", "mala", "10.3.0.1").andExpect(status().isUnauthorized());
        login(EMAIL, "mala", "10.3.0.1").andExpect(status().isUnauthorized());

        login("identidad@EJEMPLO.com", "mala", "10.3.0.1").andExpect(status().isTooManyRequests());
    }

    @Test
    void otraCuentaDesdeLaMismaIpTieneSuPropioCupo() throws Exception {
        agotar(EMAIL, "10.4.0.1");

        login(OTRO_EMAIL, PASSWORD, "10.4.0.1").andExpect(status().isOk());
    }

    @Test
    void pasadoElTiempoIndicadoSeVuelveAAdmitir() throws Exception {
        agotar(EMAIL, "10.5.0.1");
        login(EMAIL, PASSWORD, "10.5.0.1").andExpect(status().isTooManyRequests());

        reloj.avanzar(Duration.ofSeconds(20));

        login(EMAIL, PASSWORD, "10.5.0.1").andExpect(status().isOk());
    }

    @Test
    void renovarMuchasVecesLaMismaSesionSeLimitaPeroOtraSesionNo() throws Exception {
        String sesionA = refreshDe(login(EMAIL, PASSWORD, "10.6.0.1").andExpect(status().isOk()));
        String sesionB = refreshDe(login(OTRO_EMAIL, PASSWORD, "10.6.0.2").andExpect(status().isOk()));

        for (int i = 0; i < 3; i++) {
            sesionA = refreshDe(renovar(sesionA, "10.6.0.3").andExpect(status().isOk()));
        }

        renovar(sesionA, "10.6.0.3")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
        renovar(sesionB, "10.6.0.3").andExpect(status().isOk());
    }

    @Test
    void cambiarDeIpNoDaUnCupoNuevoParaRenovarLaMismaSesion() throws Exception {
        String sesion = refreshDe(login(EMAIL, PASSWORD, "10.7.0.1").andExpect(status().isOk()));
        for (int i = 0; i < 3; i++) {
            sesion = refreshDe(renovar(sesion, "10.7.0.2").andExpect(status().isOk()));
        }

        renovar(sesion, "10.7.0.99").andExpect(status().isTooManyRequests());
    }

    // Contraseña incorrecta: cada intento que pasa el límite responde 401
    private void agotar(String email, String ip) throws Exception {
        for (int i = 0; i < 3; i++) {
            login(email, "incorrecta", ip).andExpect(status().isUnauthorized());
        }
    }

    private ResultActions login(String email, String password, String ip) throws Exception {
        return enviar(ip, post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    private ResultActions renovar(String refreshToken, String ip) throws Exception {
        return enviar(ip, post("/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}"));
    }

    private ResultActions enviar(String ip,
                                 org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder peticion)
            throws Exception {
        return mockMvc.perform(peticion.with(solicitud -> {
            solicitud.setRemoteAddr(ip);
            return solicitud;
        }));
    }

    private static String refreshDe(ResultActions respuesta) throws Exception {
        return JsonPath.read(respuesta.andReturn().getResponse().getContentAsString(), "$.refreshToken");
    }

}
