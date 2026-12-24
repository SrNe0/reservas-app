package com.reservas.api.limite;

import java.time.Duration;
import java.util.Optional;

/** Cuenta peticiones por clave y decide si una más cabe en el límite. */
public interface Limitador {

    /** Gasta una ficha. Vacío si la petición pasa; si no, cuánto falta para que haya una disponible. */
    Optional<Duration> consumir(String clave);

}
