package com.reservas.api.recordatorio;

import com.reservas.api.negocio.Negocio;
import com.reservas.api.reserva.Reserva;
import com.reservas.api.servicio.Servicio;
import com.reservas.api.usuario.Usuario;
import org.springframework.mail.SimpleMailMessage;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

// Sin dependencias de Spring ni de la red: el contenido se prueba con objetos normales
final class ComponedorDeRecordatorio {

    private static final DateTimeFormatter FECHA_Y_HORA =
            DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'de' yyyy, HH:mm", Locale.of("es", "CO"));

    private ComponedorDeRecordatorio() {
    }

    static SimpleMailMessage componer(String remitente, Usuario cliente, Negocio negocio,
                                      Servicio servicio, Reserva reserva) {
        // El cliente lee la hora del lugar al que va, no la del servidor
        ZoneId zona = ZoneId.of(negocio.getZonaHoraria());
        String cuando = FECHA_Y_HORA.format(reserva.getInicio().atZone(zona));

        SimpleMailMessage correo = new SimpleMailMessage();
        correo.setFrom(remitente);
        correo.setTo(cliente.getEmail());
        correo.setSubject("Recordatorio: tu reserva en " + negocio.getNombre());
        correo.setText("""
                Hola %s:

                Te recordamos tu reserva.

                Negocio: %s
                Servicio: %s
                Fecha y hora: %s (%s)
                """.formatted(cliente.getNombre(), negocio.getNombre(), servicio.getNombre(),
                cuando, zona.getId()));
        return correo;
    }

}
