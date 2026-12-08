package com.reservas.api.recordatorio;

import com.reservas.api.negocio.Negocio;
import com.reservas.api.negocio.NegocioRepository;
import com.reservas.api.reserva.EstadoReserva;
import com.reservas.api.reserva.Reserva;
import com.reservas.api.reserva.ReservaRepository;
import com.reservas.api.servicio.Servicio;
import com.reservas.api.servicio.ServicioRepository;
import com.reservas.api.usuario.Usuario;
import com.reservas.api.usuario.UsuarioRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.time.Clock;

// Sin @Transactional a propósito: no se retiene una conexión de la base mientras responde el SMTP
@Service
public class EnvioDeRecordatorios {

    private final ReservaRepository reservas;
    private final NegocioRepository negocios;
    private final ServicioRepository servicios;
    private final UsuarioRepository usuarios;
    private final JavaMailSender correo;
    private final Clock reloj;
    private final String remitente;

    public EnvioDeRecordatorios(ReservaRepository reservas, NegocioRepository negocios,
                                ServicioRepository servicios, UsuarioRepository usuarios,
                                JavaMailSender correo, Clock reloj,
                                @Value("${app.correo.remitente}") String remitente) {
        this.reservas = reservas;
        this.negocios = negocios;
        this.servicios = servicios;
        this.usuarios = usuarios;
        this.correo = correo;
        this.reloj = reloj;
        this.remitente = remitente;
    }

    /**
     * Envía el recordatorio si todavía tiene sentido. Devuelve false si no hay nada que enviar;
     * un fallo del servidor de correo se propaga como MailException para poder reintentar.
     */
    public boolean enviar(Long reservaId) {
        Reserva reserva = reservas.findById(reservaId).orElse(null);
        if (reserva == null || reserva.getEstado() != EstadoReserva.CONFIRMADA
                || !reserva.getInicio().isAfter(reloj.instant())) {
            return false;
        }
        Usuario cliente = usuarios.findById(reserva.getClienteId()).orElseThrow();
        // La cuenta heredada de la migración V7 no tiene una dirección de correo
        if (!cliente.getEmail().contains("@")) {
            return false;
        }
        Negocio negocio = negocios.findById(reserva.getNegocioId()).orElseThrow();
        Servicio servicio = servicios.findById(reserva.getServicioId()).orElseThrow();

        correo.send(ComponedorDeRecordatorio.componer(remitente, cliente, negocio, servicio, reserva));
        return true;
    }

}
