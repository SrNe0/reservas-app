package com.reservas.api.limite;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;

/** 429 con la cabecera Retry-After, para los límites que se aplican dentro de los servicios. */
public class DemasiadasPeticionesException extends ResponseStatusException {

    private final Duration espera;

    public DemasiadasPeticionesException(Duration espera) {
        super(HttpStatus.TOO_MANY_REQUESTS, "Demasiadas peticiones. Vuelve a intentarlo en unos segundos.");
        this.espera = espera;
    }

    @Override
    public HttpHeaders getHeaders() {
        HttpHeaders cabeceras = new HttpHeaders();
        cabeceras.set(HttpHeaders.RETRY_AFTER, String.valueOf(espera.toSeconds()));
        return cabeceras;
    }

}
