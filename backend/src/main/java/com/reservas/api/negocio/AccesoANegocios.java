package com.reservas.api.negocio;

import com.reservas.api.auth.DatosDelToken;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** El único sitio donde se decide si alguien puede gestionar un negocio y lo que cuelga de él. */
@Component
public class AccesoANegocios {

    private final NegocioRepository repositorio;

    public AccesoANegocios(NegocioRepository repositorio) {
        this.repositorio = repositorio;
    }

    /**
     * Devuelve el negocio si quien pregunta puede gestionarlo. Un negocio ajeno responde 404, igual que
     * uno inexistente, para no confirmar qué ids pertenecen a otros.
     */
    public Negocio exigirGestion(Long negocioId, DatosDelToken quien) {
        return repositorio.findById(negocioId)
                .filter(negocio -> negocio.loGestiona(quien))
                .orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe el negocio " + negocioId));
    }

}
