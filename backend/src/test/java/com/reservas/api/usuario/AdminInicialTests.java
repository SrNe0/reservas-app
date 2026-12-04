package com.reservas.api.usuario;

import com.reservas.api.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class AdminInicialTests {

    @Autowired
    private UsuarioRepository usuarios;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void sinVariablesNoCreaNadaNiFalla() {
        arrancar("", "");

        assertThat(usuarios.count()).isZero();
    }

    @Test
    void creaElAdministradorConLaContrasenaHasheada() {
        arrancar("  Admin@Ejemplo.COM ", "claveDePrueba123");

        Usuario admin = usuarios.findByEmailIgnoreCase("admin@ejemplo.com").orElseThrow();
        assertThat(admin.getEmail()).isEqualTo("admin@ejemplo.com");
        assertThat(admin.getRol()).isEqualTo(Rol.ADMIN);
        assertThat(passwordEncoder.matches("claveDePrueba123", admin.getPasswordHash())).isTrue();
    }

    @Test
    void siYaHayUnAdministradorNoCreaOtro() {
        arrancar("primero@ejemplo.com", "claveDePrueba123");

        arrancar("segundo@ejemplo.com", "claveDePrueba123");

        assertThat(usuarios.count()).isEqualTo(1);
    }

    @Test
    void noAsciendeUnaCuentaQueYaExiste() {
        usuarios.save(new Usuario("ana@ejemplo.com", "hash", "Ana", Rol.CLIENTE));

        arrancar("ana@ejemplo.com", "claveDePrueba123");

        assertThat(usuarios.findByEmailIgnoreCase("ana@ejemplo.com").orElseThrow().getRol()).isEqualTo(Rol.CLIENTE);
        assertThat(usuarios.existsByRol(Rol.ADMIN)).isFalse();
    }

    @Test
    void unaConfiguracionIncompletaODebilImpideArrancar() {
        assertThatThrownBy(() -> arrancar("admin@ejemplo.com", "")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> arrancar("", "claveDePrueba123")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> arrancar("admin@ejemplo.com", "corta")).isInstanceOf(IllegalStateException.class);
        // 40 letras «ñ» son 80 bytes: más de lo que BCrypt admite
        assertThatThrownBy(() -> arrancar("admin@ejemplo.com", "ñ".repeat(40)))
                .isInstanceOf(IllegalStateException.class);
    }

    private void arrancar(String email, String password) {
        new AdminInicial(usuarios, passwordEncoder, email, password).run(new DefaultApplicationArguments());
    }

}
