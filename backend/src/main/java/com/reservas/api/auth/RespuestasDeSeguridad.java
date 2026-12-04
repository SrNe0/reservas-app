package com.reservas.api.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Qué responder cuando la cadena de filtros rechaza una petición: 401 si no se sabe quién es y 403
 * si se sabe pero no tiene permiso. Ocurre antes de llegar a ningún controlador, así que se delega
 * en el mismo manejador de errores para que el formato sea igual al del resto de la API.
 */
@Component
public class RespuestasDeSeguridad implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final HandlerExceptionResolver errores;

    public RespuestasDeSeguridad(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver errores) {
        this.errores = errores;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException e) {
        // El estándar pide indicar en un 401 cómo hay que autenticarse
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        errores.resolveException(request, response, null, e);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException e) {
        errores.resolveException(request, response, null, e);
    }

}
