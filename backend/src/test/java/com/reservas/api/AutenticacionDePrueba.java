package com.reservas.api;

import com.reservas.api.auth.JwtService;
import com.reservas.api.usuario.Rol;
import com.reservas.api.usuario.Usuario;
import com.reservas.api.usuario.UsuarioRepository;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Ayudantes de autenticación para las pruebas: tokens reales, firmados con la clave de pruebas. */
public final class AutenticacionDePrueba {

    private AutenticacionDePrueba() {
    }

    /** Cabecera {@code Authorization} de un usuario guardado en la base. */
    public static String bearer(JwtService jwt, Usuario usuario) {
        return "Bearer " + jwt.emitir(usuario);
    }

    /**
     * Cabecera con un rol y un id que no corresponde a nadie. Sirve para probar permisos por rol; para
     * crear datos o comprobar de quién son hace falta un usuario real.
     */
    public static String bearer(JwtService jwt, Rol rol) {
        Usuario usuario = new Usuario("prueba@ejemplo.com", "hash", "Prueba", rol);
        ReflectionTestUtils.setField(usuario, "id", Long.MAX_VALUE);
        return bearer(jwt, usuario);
    }

    /** El administrador con el que van las peticiones al importar {@link ComoAdmin}. */
    public record Administrador(Long id) {
    }

    /**
     * Al importarla, todas las peticiones de MockMvc van autenticadas como ADMIN. Es para las pruebas
     * que ejercitan la lógica de la API y no los permisos.
     */
    @TestConfiguration
    public static class ComoAdmin {

        @Bean
        Administrador administradorDePrueba(UsuarioRepository usuarios) {
            String email = "admin-" + UUID.randomUUID() + "@pruebas.local";
            Usuario guardado = usuarios.save(new Usuario(email, "hash", "Admin de pruebas", Rol.ADMIN));
            return new Administrador(guardado.getId());
        }

        @Bean
        MockMvcBuilderCustomizer peticionesComoAdmin(JwtService jwt, UsuarioRepository usuarios,
                                                     Administrador admin) {
            String cabecera = bearer(jwt, usuarios.findById(admin.id()).orElseThrow());
            return builder -> builder.defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, cabecera));
        }

    }

}
