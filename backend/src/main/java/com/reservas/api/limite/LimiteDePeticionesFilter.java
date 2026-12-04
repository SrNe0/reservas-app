package com.reservas.api.limite;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Limita las peticiones por dirección IP en tres cupos independientes: uno estrecho para login y
 * registro, uno intermedio para renovar sesión y otro más amplio para el resto de la API.
 *
 * <p>La IP es la de la conexión. No se lee {@code X-Forwarded-For} porque cualquiera puede inventarlo;
 * detrás de un proxy habrá que configurar Spring para que confíe solo en el de la plataforma.
 */
public class LimiteDePeticionesFilter extends OncePerRequestFilter {

    // Se compara con los matchers de Spring y no con el texto de la URI: así /auth/%6Cogin también cuenta
    private static final RequestMatcher CREDENCIALES = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/auth/login"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/auth/registro"));

    // Cupo propio: protege el bloqueo FOR UPDATE al renovar sin que un pico bloquee el login en redes NAT
    private static final RequestMatcher RENOVACION =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/auth/refresh");

    private static final RequestMatcher SALUD =
            PathPatternRequestMatcher.withDefaults().matcher("/actuator/health/**");

    // Las peticiones sin dirección de origen comparten un cupo, en vez de quedar sin límite o fallar
    private static final String ORIGEN_DESCONOCIDO = "desconocido";

    private final LimitadorDePeticiones credenciales;
    private final LimitadorDePeticiones renovacion;
    private final LimitadorDePeticiones general;
    private final HandlerExceptionResolver errores;

    public LimiteDePeticionesFilter(LimitadorDePeticiones credenciales, LimitadorDePeticiones renovacion,
                                    LimitadorDePeticiones general, HandlerExceptionResolver errores) {
        this.credenciales = credenciales;
        this.renovacion = renovacion;
        this.general = general;
        this.errores = errores;
    }

    // Docker y la plataforma de despliegue consultan la salud cada pocos segundos
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return SALUD.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain cadena) throws ServletException, IOException {
        LimitadorDePeticiones limitador = limitadorPara(request);
        String origen = Objects.requireNonNullElse(request.getRemoteAddr(), ORIGEN_DESCONOCIDO);
        Optional<Duration> espera = limitador.consumir(origen);
        if (espera.isEmpty()) {
            cadena.doFilter(request, response);
            return;
        }
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(espera.get().toSeconds()));
        // Pasa por el mismo manejador que el resto de errores, para responder con Problem Details
        errores.resolveException(request, response, null, new ResponseStatusException(
                HttpStatus.TOO_MANY_REQUESTS, "Demasiadas peticiones. Vuelve a intentarlo en unos segundos."));
    }

    private LimitadorDePeticiones limitadorPara(HttpServletRequest request) {
        if (CREDENCIALES.matches(request)) {
            return credenciales;
        }
        if (RENOVACION.matches(request)) {
            return renovacion;
        }
        return general;
    }

}
