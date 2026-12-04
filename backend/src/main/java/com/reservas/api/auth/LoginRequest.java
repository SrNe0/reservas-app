package com.reservas.api.auth;

import com.reservas.api.usuario.MaximoBytesUtf8;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank @Size(max = 254) String email,
        // Mismo tope que en el registro: lo que pase del byte 72 BCrypt lo ignoraría al comparar
        @NotBlank @MaximoBytesUtf8(72) String password
) {

    public LoginRequest {
        if (email != null) {
            email = email.trim();
        }
    }

}
