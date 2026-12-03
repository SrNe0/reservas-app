package com.reservas.api.auth;

import com.reservas.api.usuario.Usuario;
import com.reservas.api.usuario.UsuarioRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.Optional;

@Service
public class AuthService {

    private static final String CREDENCIALES_INCORRECTAS = "Credenciales incorrectas";

    private final UsuarioRepository usuarios;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwt;
    private final RefreshTokenService refreshTokens;
    // Hash de una contraseña que nadie usa: sirve para gastar el mismo tiempo de BCrypt cuando el email no existe
    private final String hashFalso;

    public AuthService(UsuarioRepository usuarios, PasswordEncoder passwordEncoder, JwtService jwt,
                       RefreshTokenService refreshTokens) {
        this.usuarios = usuarios;
        this.passwordEncoder = passwordEncoder;
        this.jwt = jwt;
        this.refreshTokens = refreshTokens;
        this.hashFalso = passwordEncoder.encode("contrasena-que-no-pertenece-a-nadie");
    }

    @Transactional
    public LoginResponse login(LoginRequest datos) {
        String email = datos.email().toLowerCase(Locale.ROOT);
        Optional<Usuario> usuario = usuarios.findByEmailIgnoreCase(email);

        // Se ejecuta BCrypt siempre, exista o no el email: si no, la respuesta sería mucho más rápida
        // para los emails que no existen y el tiempo delataría qué cuentas están registradas
        String hash = usuario.map(Usuario::getPasswordHash).orElse(hashFalso);
        boolean coincide = passwordEncoder.matches(datos.password(), hash);

        if (usuario.isEmpty() || !coincide) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, CREDENCIALES_INCORRECTAS);
        }
        return respuesta(usuario.get(), refreshTokens.emitir(usuario.get().getId()));
    }

    // Mismo noRollbackFor que la rotación: esta transacción la envuelve y no debe deshacer la revocación
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public LoginResponse renovar(RefreshRequest datos) {
        RefreshTokenService.Rotacion rotacion = refreshTokens.rotar(datos.refreshToken());
        // El rol sale de la base: si cambió desde el login, el nuevo access token ya lo refleja
        return respuesta(rotacion.usuario(), rotacion.refreshToken());
    }

    public void cerrarSesion(RefreshRequest datos) {
        refreshTokens.revocar(datos.refreshToken());
    }

    private LoginResponse respuesta(Usuario usuario, String refreshToken) {
        return LoginResponse.bearer(jwt.emitir(usuario), jwt.segundosDeVida(), refreshToken);
    }

}
