package com.reservas.api.auth;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

@RestController
@RequestMapping("/auth")
@Tag(name = "Autenticación")
public class AuthController {

    private final AuthService servicio;

    public AuthController(AuthService servicio) {
        this.servicio = servicio;
    }

    @PostMapping("/login")
    @Operation(summary = "Inicia sesión",
            description = "Devuelve un access token JWT de vida corta para enviar en la cabecera "
                    + "Authorization: Bearer y un refresh token para renovarlo. Con un email inexistente o una contraseña incorrecta la "
                    + "respuesta es la misma (401), para no revelar qué cuentas existen.")
    public LoginResponse login(@Valid @RequestBody LoginRequest datos, HttpServletRequest peticion) {
        // La IP de la conexión, no X-Forwarded-For: cualquiera puede inventarla (ver el límite por IP)
        return servicio.login(datos, Objects.requireNonNullElse(peticion.getRemoteAddr(), "desconocido"));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Renueva la sesión",
            description = "Cambia un refresh token por un access token y un refresh token nuevos; el anterior "
                    + "deja de valer. Reutilizar uno ya usado revoca toda la sesión. 401 si no es válido.")
    public LoginResponse renovar(@Valid @RequestBody RefreshRequest datos) {
        return servicio.renovar(datos);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Cierra la sesión",
            description = "Revoca el refresh token y los de su misma sesión. Responde 204 aunque el token "
                    + "no exista. El access token ya emitido sigue valiendo hasta que caduque.")
    public void cerrarSesion(@Valid @RequestBody RefreshRequest datos) {
        servicio.cerrarSesion(datos);
    }

}
