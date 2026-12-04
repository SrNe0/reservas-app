package com.reservas.api.servicio;

import com.reservas.api.auth.DatosDelToken;
import com.reservas.api.auth.OpenApiConfig;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/negocios/{negocioId}/servicios")
@Tag(name = "Servicios")
public class ServicioController {

    private final ServicioService servicio;

    public ServicioController(ServicioService servicio) {
        this.servicio = servicio;
    }

    @SecurityRequirement(name = OpenApiConfig.ESQUEMA_BEARER)
    @PostMapping
    public ResponseEntity<ServicioResponse> crear(@PathVariable Long negocioId,
                                                  @Valid @RequestBody ServicioRequest datos,
                                                  @AuthenticationPrincipal DatosDelToken quien) {
        ServicioResponse creado = servicio.crear(negocioId, datos, quien);
        URI ubicacion = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(creado.id()).toUri();
        return ResponseEntity.created(ubicacion).body(creado);
    }

    @GetMapping
    public List<ServicioResponse> listar(@PathVariable Long negocioId) {
        return servicio.listar(negocioId);
    }

    @GetMapping("/{id}")
    public ServicioResponse obtener(@PathVariable Long negocioId, @PathVariable Long id) {
        return servicio.obtener(negocioId, id);
    }

    @SecurityRequirement(name = OpenApiConfig.ESQUEMA_BEARER)
    @PutMapping("/{id}")
    public ServicioResponse actualizar(@PathVariable Long negocioId, @PathVariable Long id,
                                       @Valid @RequestBody ServicioActualizarRequest datos,
                                       @AuthenticationPrincipal DatosDelToken quien) {
        return servicio.actualizar(negocioId, id, datos, quien);
    }

    @SecurityRequirement(name = OpenApiConfig.ESQUEMA_BEARER)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> eliminar(@PathVariable Long negocioId, @PathVariable Long id,
                                         @AuthenticationPrincipal DatosDelToken quien) {
        servicio.eliminar(negocioId, id, quien);
        return ResponseEntity.noContent().build();
    }

}
