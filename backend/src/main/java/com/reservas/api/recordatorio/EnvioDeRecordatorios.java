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
import java.time.Duration;
import java.time.Instant;

// Sin @Transactional a propósito: no se retiene una conexión de la base mientras responde el SMTP
@Service
public class EnvioDeRecordatorios {

    // El recordatorio sale esta antelación antes del inicio de la reserva
    public static final Duration ANTELACION = Duration.ofHours(24);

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
     * Envía el recordatorio si todavía tiene sentido. Un fallo del servidor de correo se propaga como
     * MailException para que la tarea se pueda reintentar.
     */
    public ResultadoDeEnvio enviar(Long reservaId) {
        Reserva reserva = reservas.findById(reservaId).orElse(null);
        Instant ahora = reloj.instant();
        if (reserva == null || reserva.getEstado() != EstadoReserva.CONFIRMADA
                || reserva.getRecordatorioEnviadoEn() != null || !reserva.getInicio().isAfter(ahora)) {
            return ResultadoDeEnvio.NO_APLICA;
        }
        // La tarea puede venir de una hora anterior a una reprogramación: no se adelanta el aviso
        if (ahora.isBefore(reserva.getInicio().minus(ANTELACION))) {
            return ResultadoDeEnvio.ANTICIPADO;
        }
        Usuario cliente = usuarios.findById(reserva.getClienteId()).orElseThrow();
        // La cuenta heredada de la migración V7 no tiene una dirección de correo
        if (!cliente.getEmail().contains("@")) {
            return ResultadoDeEnvio.NO_APLICA;
        }
        Negocio negocio = negocios.findById(reserva.getNegocioId()).orElseThrow();
        Servicio servicio = servicios.findById(reserva.getServicioId()).orElseThrow();

        correo.send(ComponedorDeRecordatorio.componer(remitente, cliente, negocio, servicio, reserva));
        // Si la aplicación cae justo aquí, el aviso se repetirá: preferimos repetir a perderlo
        reservas.marcarRecordatorioEnviado(reserva.getId(), reloj.instant());
        return ResultadoDeEnvio.ENVIADO;
    }

}
