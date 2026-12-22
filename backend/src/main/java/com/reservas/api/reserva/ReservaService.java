package com.reservas.api.reserva;

import com.reservas.api.auth.DatosDelToken;
import com.reservas.api.disponibilidad.DisponibilidadService;
import com.reservas.api.disponibilidad.Tramo;
import com.reservas.api.negocio.AccesoANegocios;
import com.reservas.api.negocio.Negocio;
import com.reservas.api.negocio.NegocioRepository;
import com.reservas.api.recurso.Recurso;
import com.reservas.api.recurso.RecursoRepository;
import com.reservas.api.servicio.Servicio;
import com.reservas.api.servicio.ServicioRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

@Service
public class ReservaService {

    // Nombre de la restricción EXCLUDE creada en la migración V5
    private static final String RESTRICCION_SOLAPE = "ex_reserva_recurso_solape";

    // Cancelar o reprogramar exige al menos esta antelación respecto al inicio de la reserva
    static final Duration ANTICIPACION_MINIMA = Duration.ofHours(2);

    private final ReservaRepository repositorio;
    private final NegocioRepository negocios;
    private final RecursoRepository recursos;
    private final ServicioRepository servicios;
    private final DisponibilidadService disponibilidad;
    private final AccesoANegocios acceso;
    private final Clock reloj;
    private final ApplicationEventPublisher eventos;

    public ReservaService(ReservaRepository repositorio, NegocioRepository negocios,
                          RecursoRepository recursos, ServicioRepository servicios,
                          DisponibilidadService disponibilidad, AccesoANegocios acceso, Clock reloj,
                          ApplicationEventPublisher eventos) {
        this.repositorio = repositorio;
        this.negocios = negocios;
        this.recursos = recursos;
        this.servicios = servicios;
        this.disponibilidad = disponibilidad;
        this.acceso = acceso;
        this.reloj = reloj;
        this.eventos = eventos;
    }

    @Transactional
    public ReservaResponse crear(Long negocioId, ReservaRequest datos, DatosDelToken quien) {
        Negocio negocio = negocios.findById(negocioId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe el negocio " + negocioId));
        Recurso recurso = recursos.buscarBloqueandoParaReservar(datos.recursoId(), negocioId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No existe el recurso " + datos.recursoId() + " en el negocio " + negocioId));
        Servicio servicio = servicios.findByIdAndNegocioId(datos.servicioId(), negocioId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No existe el servicio " + datos.servicioId() + " en el negocio " + negocioId));

        if (!recurso.isActivo() || !servicio.isActivo()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El recurso o el servicio no están activos");
        }

        Instant fin = datos.inicio().plus(Duration.ofMinutes(servicio.getDuracionMin()));
        verificarTurno(negocio, recurso, servicio, new Tramo(datos.inicio(), fin), null);

        Reserva reserva = new Reserva(negocioId, servicio.getId(), recurso.getId(),
                datos.inicio(), fin, servicio.getPrecio(), quien.usuarioId());
        try {
            Reserva guardada = repositorio.save(reserva);
            // Quien lo escucha espera al commit: si la transacción se deshace, el evento se descarta
            eventos.publishEvent(new ReservaProgramada(guardada.getId(), guardada.getInicio()));
            eventos.publishEvent(new DisponibilidadCambiada(
                    negocioId, guardada.getRecursoId(), fechaLocal(negocio, guardada.getInicio())));
            return ReservaResponse.de(guardada);
        } catch (DataIntegrityViolationException e) {
            if (!violaLaRestriccionDeSolape(e)) {
                throw e;
            }
            throw turnoOcupado();
        }
    }

    @Transactional(readOnly = true)
    public List<ReservaResponse> listar(Long negocioId, Long recursoId, DatosDelToken quien) {
        acceso.exigirGestion(negocioId, quien);
        List<Reserva> reservas = recursoId == null
                ? repositorio.findByNegocioIdOrderByInicio(negocioId)
                : repositorio.findByNegocioIdAndRecursoIdOrderByInicio(negocioId, recursoId);
        return reservas.stream().map(ReservaResponse::de).toList();
    }

    @Transactional(readOnly = true)
    public ReservaResponse obtener(Long negocioId, Long id, DatosDelToken quien) {
        Reserva reserva = repositorio.findByIdAndNegocioId(id, negocioId)
                .orElseThrow(() -> reservaNoEncontrada(negocioId, id));
        exigirAccesoAReserva(reserva, quien);
        return ReservaResponse.de(reserva);
    }

    @Transactional
    public ReservaResponse cancelar(Long negocioId, Long id, DatosDelToken quien) {
        Reserva reserva = buscarReservaModificable(negocioId, id, quien);
        Negocio negocio = negocios.findById(negocioId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe el negocio " + negocioId));
        reserva.cancelar();
        eventos.publishEvent(new ReservaCancelada(reserva.getId()));
        eventos.publishEvent(new DisponibilidadCambiada(
                negocioId, reserva.getRecursoId(), fechaLocal(negocio, reserva.getInicio())));
        return ReservaResponse.de(reserva);
    }

    @Transactional
    public ReservaResponse reprogramar(Long negocioId, Long id, ReprogramarRequest datos, DatosDelToken quien) {
        Negocio negocio = negocios.findById(negocioId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe el negocio " + negocioId));
        Reserva reserva = buscarReservaModificable(negocioId, id, quien);

        Long recursoDestinoId = datos.recursoId() != null ? datos.recursoId() : reserva.getRecursoId();
        Recurso recurso = recursos.buscarBloqueandoParaReservar(recursoDestinoId, negocioId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No existe el recurso " + recursoDestinoId + " en el negocio " + negocioId));
        Servicio servicio = servicios.findByIdAndNegocioId(reserva.getServicioId(), negocioId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No existe el servicio " + reserva.getServicioId() + " en el negocio " + negocioId));

        if (!recurso.isActivo() || !servicio.isActivo()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El recurso o el servicio no están activos");
        }

        Instant nuevoFin = datos.inicio().plus(Duration.ofMinutes(servicio.getDuracionMin()));
        verificarTurno(negocio, recurso, servicio, new Tramo(datos.inicio(), nuevoFin), reserva.getId());

        Long recursoAnteriorId = reserva.getRecursoId();
        LocalDate fechaAnterior = fechaLocal(negocio, reserva.getInicio());
        LocalDate fechaNueva = fechaLocal(negocio, datos.inicio());

        reserva.reprogramar(recurso.getId(), datos.inicio(), nuevoFin);
        try {
            // Forzar el UPDATE aquí para que cualquier violación de ex_reserva_recurso_solape ocurra dentro del try
            repositorio.flush();
            eventos.publishEvent(new ReservaProgramada(reserva.getId(), reserva.getInicio()));
            eventos.publishEvent(new DisponibilidadCambiada(negocioId, recursoAnteriorId, fechaAnterior));
            if (!recurso.getId().equals(recursoAnteriorId) || !fechaNueva.equals(fechaAnterior)) {
                eventos.publishEvent(new DisponibilidadCambiada(negocioId, recurso.getId(), fechaNueva));
            }
            return ReservaResponse.de(reserva);
        } catch (DataIntegrityViolationException e) {
            if (!violaLaRestriccionDeSolape(e)) {
                throw e;
            }
            throw turnoOcupado();
        }
    }

    private void exigirAccesoAReserva(Reserva reserva, DatosDelToken quien) {
        if (reserva.getClienteId().equals(quien.usuarioId()) || quien.esAdmin()) {
            return;
        }
        boolean gestionaElNegocio = negocios.findById(reserva.getNegocioId())
                .map(negocio -> negocio.loGestiona(quien))
                .orElse(false);
        if (!gestionaElNegocio) {
            throw reservaNoEncontrada(reserva.getNegocioId(), reserva.getId());
        }
    }

    private Reserva buscarReservaModificable(Long negocioId, Long id, DatosDelToken quien) {
        Reserva reserva = repositorio.buscarBloqueando(id, negocioId)
                .orElseThrow(() -> reservaNoEncontrada(negocioId, id));
        // Comprobar acceso antes del estado o la antelación para no revelar con un 409 que la reserva existe
        exigirAccesoAReserva(reserva, quien);
        if (reserva.getEstado() == EstadoReserva.CANCELADA) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La reserva ya está cancelada");
        }
        if (reserva.getInicio().isBefore(reloj.instant().plus(ANTICIPACION_MINIMA))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Se requieren al menos 2 horas de antelación para modificar la reserva");
        }
        return reserva;
    }

    private ResponseStatusException reservaNoEncontrada(Long negocioId, Long id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND,
                "No existe la reserva " + id + " en el negocio " + negocioId);
    }

    private boolean violaLaRestriccionDeSolape(DataIntegrityViolationException e) {
        return e.getMessage() != null && e.getMessage().contains(RESTRICCION_SOLAPE);
    }

    private ResponseStatusException turnoOcupado() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "El turno ya está ocupado por otra reserva");
    }

    private void verificarTurno(Negocio negocio, Recurso recurso, Servicio servicio, Tramo candidato,
                                Long ignorarReservaId) {
        LocalDate fecha = fechaLocal(negocio, candidato.inicio());
        if (!disponibilidad.turnos(negocio, recurso, servicio, fecha, false).contains(candidato)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El inicio no corresponde a un turno válido del horario de atención");
        }
        if (!disponibilidad.turnos(negocio, recurso, servicio, fecha, true, ignorarReservaId).contains(candidato)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "El turno ya está ocupado por otra reserva");
        }
    }

    private LocalDate fechaLocal(Negocio negocio, Instant instante) {
        return instante.atZone(ZoneId.of(negocio.getZonaHoraria())).toLocalDate();
    }

}
