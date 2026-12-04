package com.reservas.api.auth;

/** Respuesta del login y de la renovación. {@code expiraEn} son los segundos de vida del access token. */
public record LoginResponse(String accessToken, String tipo, long expiraEn, String refreshToken) {

    public static LoginResponse bearer(String accessToken, long expiraEn, String refreshToken) {
        return new LoginResponse(accessToken, "Bearer", expiraEn, refreshToken);
    }

}
