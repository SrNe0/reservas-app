package com.reservas.api.usuario;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Crea el primer administrador al arrancar, con los datos de ADMIN_EMAIL y ADMIN_PASSWORD. El
 * registro público no permite pedir ese rol, y así ninguna contraseña queda en el repositorio.
 * Solo actúa mientras no exista ningún administrador.
 */
@Component
public class AdminInicial implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminInicial.class);

    private final UsuarioRepository usuarios;
    private final PasswordEncoder passwordEncoder;
    private final String email;
    private final String password;

    public AdminInicial(UsuarioRepository usuarios, PasswordEncoder passwordEncoder,
                        @Value("${app.admin.email}") String email,
                        @Value("${app.admin.password}") String password) {
        this.usuarios = usuarios;
        this.passwordEncoder = passwordEncoder;
        this.email = email.trim().toLowerCase(Locale.ROOT);
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (email.isBlank() && password.isBlank()) {
            return;
        }
        if (usuarios.existsByRol(Rol.ADMIN)) {
            return;
        }
        int bytes = password.getBytes(StandardCharsets.UTF_8).length;
        if (email.isBlank() || password.length() < 8 || bytes > 72) {
            throw new IllegalStateException(
                    "Para crear el primer administrador hacen falta ADMIN_EMAIL y ADMIN_PASSWORD (de 8 a 72 bytes)");
        }
        if (usuarios.existsByEmailIgnoreCase(email)) {
            // No se asciende una cuenta existente: quien la registró no tiene por qué ser quien administra
            log.warn("No se creó el administrador: el email de ADMIN_EMAIL ya pertenece a otra cuenta");
            return;
        }
        usuarios.save(new Usuario(email, passwordEncoder.encode(password), "Administrador", Rol.ADMIN));
        log.info("Administrador inicial creado");
    }

}
