package com.reservas.api.errores;

import com.reservas.api.logs.PeticionIdFilter;
import org.slf4j.MDC;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Añade {@code peticionId} al cuerpo de cualquier error en formato Problem Details, para que quien
 * reporte un fallo pueda darnos el identificador y encontremos su petición en los logs.
 */
@RestControllerAdvice
public class PeticionIdEnErrores implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter returnType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        // ResponseEntityExceptionHandler devuelve ResponseEntity<Object>, así que la firma no revela
        // si el cuerpo es un ProblemDetail; filtramos por instancia real en beforeBodyWrite
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body instanceof ProblemDetail problema) {
            String peticionId = MDC.get(PeticionIdFilter.CLAVE_MDC);
            if (peticionId != null && !peticionId.isBlank()) {
                problema.setProperty("peticionId", peticionId);
            }
        }
        return body;
    }

}
