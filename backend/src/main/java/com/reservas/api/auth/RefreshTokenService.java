package com.reservas.api.auth;

import com.reservas.api.usuario.Usuario;
import com.reservas.api.usuario.UsuarioRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
public class RefreshTokenService {

    private static final String REFRESH_INVALIDO = "Refresh token no válido";
    private static final int BYTES_DEL_TOKEN = 32;

    private final RefreshTokenRepository tokens;
    private final UsuarioRepository usuarios;
    private final Duration vida;
    private final Clock reloj;
    private final SecureRandom azar = new SecureRandom();

    public RefreshTokenService(RefreshTokenRepository tokens, UsuarioRepository usuarios,
                               @Value("${app.refresh.expiracion-dias}") long expiracionDias, Clock reloj) {
        this.tokens = tokens;
        this.usuarios = usuarios;
        this.vida = Duration.ofDays(expiracionDias);
        this.reloj = reloj;
    }

    /** Un token nuevo, de una familia nueva: el que se entrega al iniciar sesión. */
    @Transactional
    public String emitir(Long usuarioId) {
        return guardarNuevo(usuarioId, UUID.randomUUID(), reloj.instant());
    }

    /**
     * Cambia un refresh token por otro de la misma familia y revoca el anterior. Si llega un token ya
     * revocado, alguien está usando una copia (el dueño o un ladrón): se revoca la familia entera.
     *
     * <p>{@code noRollbackFor}: esa revocación tiene que quedar guardada aunque después se responda 401.
     */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public Rotacion rotar(String refreshToken) {
        String hash = hashDe(refreshToken);
        Usuario usuario = tokens.buscarUsuarioIdPorHash(hash)
                .flatMap(usuarios::buscarBloqueando)
                .orElseThrow(this::invalido);
        RefreshToken actual = tokens.findByTokenHash(hash).orElseThrow(this::invalido);

        Instant ahora = reloj.instant();
        if (actual.estaRevocado()) {
            tokens.revocarFamilia(actual.getFamilia(), ahora);
            throw invalido();
        }
        if (actual.haCaducado(ahora)) {
            throw invalido();
        }
        actual.revocar(ahora);
        return new Rotacion(usuario, guardarNuevo(usuario.getId(), actual.getFamilia(), ahora));
    }

    /** La sesión (familia) a la que pertenece el token, si existe. No carga el token en la transacción. */
    public Optional<UUID> familiaDe(String refreshToken) {
        return tokens.buscarFamiliaPorHash(hashDe(refreshToken));
    }

    /** Cierra la sesión a la que pertenece el token. Un token desconocido no es un error. */
    @Transactional
    public void revocar(String refreshToken) {
        String hash = hashDe(refreshToken);
        tokens.buscarUsuarioIdPorHash(hash)
                .flatMap(usuarios::buscarBloqueando)
                .flatMap(usuario -> tokens.findByTokenHash(hash))
                .ifPresent(token -> tokens.revocarFamilia(token.getFamilia(), reloj.instant()));
    }

    private String guardarNuevo(Long usuarioId, UUID familia, Instant ahora) {
        byte[] bytes = new byte[BYTES_DEL_TOKEN];
        azar.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokens.save(new RefreshToken(usuarioId, hashDe(token), familia, ahora.plus(vida)));
        return token;
    }

    // SHA-256 y no BCrypt: el token son 256 bits aleatorios, imposible de adivinar por fuerza bruta,
    // y hace falta un hash determinista para poder buscarlo en la base
    static String hashDe(String token) {
        try {
            byte[] resumen = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(resumen);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }

    private ResponseStatusException invalido() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, REFRESH_INVALIDO);
    }

    public record Rotacion(Usuario usuario, String refreshToken) {
    }

}
