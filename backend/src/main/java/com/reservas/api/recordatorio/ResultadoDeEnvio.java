package com.reservas.api.recordatorio;

public enum ResultadoDeEnvio {

    /** El correo salió y la reserva quedó marcada. */
    ENVIADO,

    /** No hay nada que enviar: cancelada, ya empezada, ya avisada, sin correo o inexistente. */
    NO_APLICA,

    /** Todavía falta tiempo: la tarea llegó antes de la hora que le corresponde. */
    ANTICIPADO

}
