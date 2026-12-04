package com.reservas.api.usuario;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegistroRequest(
        @NotBlank @Email @Size(max = 254) String email,
        // BCrypt no admite más de 72 bytes, que no son lo mismo que 72 caracteres
        @NotBlank @Size(min = 8) @MaximoBytesUtf8(72) String password,
        @NotBlank @Size(max = 120) String nombre,
        // Si no se envía, la cuenta es de CLIENTE
        TipoDeCuenta tipoDeCuenta
) {

    public RegistroRequest {
        if (email != null) {
            email = email.trim();
        }
    }

}
