package com.reservas.api.auth;

import com.reservas.api.limite.DemasiadasPeticionesException;
import com.reservas.api.limite.Limitador;
import com.reservas.api.limite.LimitadorDePeticiones;
import com.reservas.api.limite.LimitadorEnRedis;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Límites por identidad además del de IP: frenan a quien reparte sus intentos entre muchas direcciones.
 *
 * <p>La identidad del login es el par (email, IP) y no solo el email: si fuera solo el email, cualquiera
 * podría gastar el cupo de otra persona enviando intentos a su nombre y dejarla sin entrar. Con el par,
 * esos intentos solo gastan el cupo del atacante. La renovación se limita por sesión (la familia del
 * refresh token), que solo conoce quien tiene un token válido.
 */
@Component
class LimitePorIdentidad {

    private final Limitador inicioDeSesion;
    private final Limitador renovacion;

    LimitePorIdentidad(StringRedisTemplate redis, Clock reloj,
                       @Value("${app.limite.login-identidad-por-minuto}") int loginPorMinuto,
                       @Value("${app.limite.renovacion-identidad-por-minuto}") int renovacionPorMinuto) {
        this.inicioDeSesion = limitador(redis, "login-identidad", loginPorMinuto, reloj);
        this.renovacion = limitador(redis, "renovacion-identidad", renovacionPorMinuto, reloj);
    }

    /** Cuenta un intento de login. El email ya debe venir normalizado. */
    void alIniciarSesion(String email, String origen) {
        aplicar(inicioDeSesion, huella(email + "|" + origen));
    }

    void alRenovar(UUID familia) {
        aplicar(renovacion, familia.toString());
    }

    private static void aplicar(Limitador limitador, String clave) {
        limitador.consumir(clave).ifPresent(espera -> {
            throw new DemasiadasPeticionesException(espera);
        });
    }

    private static Limitador limitador(StringRedisTemplate redis, String nombre, int porMinuto, Clock reloj) {
        return new LimitadorEnRedis(redis, nombre, porMinuto, reloj, new LimitadorDePeticiones(porMinuto, reloj));
    }

    // Así los correos no quedan en claro como claves de Redis (donde cualquiera con acceso los vería)
    private static String huella(String texto) {
        try {
            byte[] resumen = MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(resumen);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

}
