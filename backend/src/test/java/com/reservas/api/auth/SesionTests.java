package com.reservas.api.auth;

import com.jayway.jsonpath.JsonPath;
import com.reservas.api.TestcontainersConfiguration;
import com.reservas.api.usuario.Rol;
import com.reservas.api.usuario.Usuario;
import com.reservas.api.usuario.UsuarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sin {@code @Transactional}: cada petición confirma su propia transacción, que es lo único que permite
 * comprobar que la revocación por reutilización queda guardada aunque la respuesta sea 401.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SesionTests {

    private static final String EMAIL = "sesion@ejemplo.com";
    private static final String PASSWORD = "miPasswordSegura123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UsuarioRepository usuarios;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwt;

    @Autowired
    private JdbcTemplate jdbc;

    private Usuario ana;

    @BeforeEach
    void crearUsuario() {
        ana = usuarios.save(new Usuario(EMAIL, passwordEncoder.encode(PASSWORD), "Ana", Rol.CLIENTE));
    }

    @AfterEach
    void limpiar() {
        // Los refresh tokens caen en cascada
        jdbc.update("DELETE FROM usuario WHERE email = ?", EMAIL);
    }

    @Test
    void elLoginEntregaUnRefreshTokenYEnLaBaseSoloQuedaSuHash() throws Exception {
        String refresh = iniciarSesion();

        List<String> guardados = jdbc.queryForList(
                "SELECT token_hash FROM refresh_token WHERE usuario_id = ?", String.class, ana.getId());

        assertThat(refresh).hasSizeGreaterThanOrEqualTo(43);
        assertThat(guardados).containsExactly(RefreshTokenService.hashDe(refresh));
        assertThat(guardados).doesNotContain(refresh);
    }

    @Test
    void renovarEntregaTokensNuevosYElAnteriorDejaDeValer() throws Exception {
        String primero = iniciarSesion();

        String cuerpo = renovar(primero)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("Bearer"))
                .andReturn().getResponse().getContentAsString();
        String segundo = JsonPath.read(cuerpo, "$.refreshToken");
        String access = JsonPath.read(cuerpo, "$.accessToken");

        assertThat(segundo).isNotEqualTo(primero);
        assertThat(jwt.validar(access)).isEqualTo(new DatosDelToken(ana.getId(), Rol.CLIENTE));
        renovar(primero).andExpect(status().isUnauthorized());
    }

    @Test
    void reutilizarUnTokenRotadoRevocaTodaLaSesion() throws Exception {
        String robado = iniciarSesion();
        String vigente = refreshDe(renovar(robado).andExpect(status().isOk()));

        renovar(robado)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        // El token que seguía vigente cae también: no se sabe cuál de las dos partes es la legítima
        renovar(vigente).andExpect(status().isUnauthorized());
    }

    @Test
    void laReutilizacionNoAfectaAOtraSesionDelMismoUsuario() throws Exception {
        String portatil = iniciarSesion();
        String movil = iniciarSesion();
        renovar(portatil).andExpect(status().isOk());

        renovar(portatil).andExpect(status().isUnauthorized());

        renovar(movil).andExpect(status().isOk());
    }

    @Test
    void trasCerrarSesionElRefreshTokenNoSirveYRepetirElCierreNoEsError() throws Exception {
        String refresh = iniciarSesion();

        cerrarSesion(refresh).andExpect(status().isNoContent());

        renovar(refresh).andExpect(status().isUnauthorized());
        cerrarSesion(refresh).andExpect(status().isNoContent());
        cerrarSesion("token-que-no-existe").andExpect(status().isNoContent());
    }

    @Test
    void unTokenCaducadoNoSePuedeRenovar() throws Exception {
        String refresh = iniciarSesion();
        jdbc.update("UPDATE refresh_token SET expira_en = now() - interval '1 second' WHERE usuario_id = ?",
                ana.getId());

        renovar(refresh).andExpect(status().isUnauthorized());
    }

    @Test
    void elNuevoAccessTokenLlevaElRolActual() throws Exception {
        String refresh = iniciarSesion();
        jdbc.update("UPDATE usuario SET rol = 'NEGOCIO' WHERE id = ?", ana.getId());

        String cuerpo = renovar(refresh).andReturn().getResponse().getContentAsString();

        assertThat(jwt.validar(JsonPath.read(cuerpo, "$.accessToken")).rol()).isEqualTo(Rol.NEGOCIO);
    }

    @Test
    void unTokenDesconocidoDa401YUnoVacio400() throws Exception {
        renovar("token-inventado").andExpect(status().isUnauthorized());
        renovar("").andExpect(status().isBadRequest());
    }

    @Test
    void diezRenovacionesSimultaneasDelMismoTokenSoloUnaPasaYLaSesionQuedaRevocada() throws Exception {
        String refresh = iniciarSesion();
        int hilos = 10;
        ExecutorService ejecutor = Executors.newFixedThreadPool(hilos);
        CountDownLatch listos = new CountDownLatch(hilos);
        CountDownLatch salida = new CountDownLatch(1);
        try {
            List<Future<Integer>> respuestas = new ArrayList<>();
            for (int i = 0; i < hilos; i++) {
                respuestas.add(ejecutor.submit(() -> {
                    listos.countDown();
                    salida.await();
                    return renovar(refresh).andReturn().getResponse().getStatus();
                }));
            }
            assertThat(listos.await(10, TimeUnit.SECONDS)).isTrue();
            salida.countDown();

            List<Integer> estados = new ArrayList<>();
            for (Future<Integer> respuesta : respuestas) {
                estados.add(respuesta.get(30, TimeUnit.SECONDS));
            }
            assertThat(estados).filteredOn(estado -> estado == 200).hasSize(1);
            assertThat(estados).filteredOn(estado -> estado == 401).hasSize(hilos - 1);
        } finally {
            ejecutor.shutdownNow();
        }

        Integer vigentes = jdbc.queryForObject(
                "SELECT count(*) FROM refresh_token WHERE usuario_id = ? AND revocado_en IS NULL",
                Integer.class, ana.getId());
        assertThat(vigentes).isZero();
    }

    private String iniciarSesion() throws Exception {
        return refreshDe(mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()));
    }

    private ResultActions renovar(String refreshToken) throws Exception {
        return mockMvc.perform(post("/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}"));
    }

    private ResultActions cerrarSesion(String refreshToken) throws Exception {
        return mockMvc.perform(post("/auth/logout")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}"));
    }

    private static String refreshDe(ResultActions respuesta) throws Exception {
        return JsonPath.read(respuesta.andReturn().getResponse().getContentAsString(), "$.refreshToken");
    }

}
