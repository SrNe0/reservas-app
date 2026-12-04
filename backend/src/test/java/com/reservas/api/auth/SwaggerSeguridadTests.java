package com.reservas.api.auth;

import com.reservas.api.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SwaggerSeguridadTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void laDocumentacionDeclaraElEsquemaBearerJwtYElLogin() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.bearerFormat").value("JWT"))
                .andExpect(jsonPath("$.paths['/auth/login'].post").exists());
    }

    @Test
    void soloLasOperacionesProtegidasPidenElToken() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.paths['/negocios'].post.security[0].bearerAuth").exists())
                .andExpect(jsonPath("$.paths['/negocios'].get.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/negocios/{negocioId}/servicios/{id}'].delete.security[0].bearerAuth").exists())
                .andExpect(jsonPath("$.paths['/negocios/{negocioId}/reservas'].get.security[0].bearerAuth").exists())
                .andExpect(jsonPath("$.paths['/negocios/{negocioId}/recursos/{recursoId}/disponibilidad'].get.security")
                        .doesNotExist())
                .andExpect(jsonPath("$.paths['/auth/login'].post.security").doesNotExist());
    }

}
