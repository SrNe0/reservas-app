package com.reservas.api.logs;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Da a cada petición un identificador que acompaña a todas sus líneas de log y vuelve en la respuesta,
 * para poder reconstruir lo que pasó con una sola búsqueda.
 *
 * <p>Va el primero de la cadena, delante de Spring Security y del límite de peticiones: así hasta un
 * 401 o un 429 llevan identificador.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PeticionIdFilter extends OncePerRequestFilter {

    public static final String CABECERA = "X-Request-Id";
    public static final String CLAVE_MDC = "peticionId";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain cadena) throws ServletException, IOException {
        String id = UUID.randomUUID().toString();
        MDC.put(CLAVE_MDC, id);
        response.setHeader(CABECERA, id);
        try {
            cadena.doFilter(request, response);
        } finally {
            // Los hilos del servidor se reutilizan: sin limpiar, la siguiente petición heredaría este id
            MDC.remove(CLAVE_MDC);
        }
    }

}
