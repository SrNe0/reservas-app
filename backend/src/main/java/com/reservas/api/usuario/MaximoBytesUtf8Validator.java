package com.reservas.api.usuario;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.nio.charset.StandardCharsets;

public class MaximoBytesUtf8Validator implements ConstraintValidator<MaximoBytesUtf8, CharSequence> {

    private int maximo;

    @Override
    public void initialize(MaximoBytesUtf8 anotacion) {
        this.maximo = anotacion.value();
    }

    @Override
    public boolean isValid(CharSequence valor, ConstraintValidatorContext contexto) {
        // Convención de Bean Validation: null se deja pasar; exigirlo le toca a @NotBlank o @NotNull
        if (valor == null) {
            return true;
        }
        return valor.toString().getBytes(StandardCharsets.UTF_8).length <= maximo;
    }

}
