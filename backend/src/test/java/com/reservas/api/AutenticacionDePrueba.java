package com.reservas.api;

import com.reservas.api.auth.JwtService;
import com.reservas.api.usuario.Rol;
import com.reservas.api.usuario.Usuario;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.test.util.ReflectionTestUtils;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Ayudantes de autenticación para las pruebas: tokens reales, firmados con la clave de pruebas. */
public final class AutenticacionDePrueba {

    private AutenticacionDePrueba() {
    }

    /** Valor de la cabecera {@code Authorization} para un usuario con ese rol. */
    public static String bearer(JwtService jwt, Rol rol) {
        Usuario usuario = new Usuario("prueba@ejemplo.com", "hash", "Prueba", rol);
        // El token no se comprueba contra la base, así que basta con un id cualquiera
        ReflectionTestUtils.setField(usuario, "id", 1L);
        return "Bearer " + jwt.emitir(usuario);
    }

    /**
     * Al importarla, todas las peticiones de MockMvc van autenticadas como ADMIN. Es para las pruebas
     * que ejercitan la lógica de la API y no los permisos.
     */
    @TestConfiguration
    public static class ComoAdmin {

        @Bean
        MockMvcBuilderCustomizer peticionesComoAdmin(JwtService jwt) {
            return builder -> builder.defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, bearer(jwt, Rol.ADMIN)));
        }

    }

}
