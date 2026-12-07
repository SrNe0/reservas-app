package com.reservas.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Redis es una dependencia degradable: sin él se sigue reservando, así que su caída no debe marcar la
 * API como no saludable. La propiedad extra le da a esta clase un contexto propio, porque para Redis.
 */
@SpringBootTest(properties = "prueba.contexto=salud-sin-redis")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class SaludSinRedisTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private GenericContainer<?> redis;

    @Test
    void conRedisCaidoLaApiSigueSaludable() throws Exception {
        redis.stop();

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

}
