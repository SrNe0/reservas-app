package com.reservas.api.negocio;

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
@RequestMapping("/negocios")
@Tag(name = "Negocios")
public class NegocioController {

    private final NegocioService servicio;

    public NegocioController(NegocioService servicio) {
        this.servicio = servicio;
    }

    @SecurityRequirement(name = OpenApiConfig.ESQUEMA_BEARER)
    @PostMapping
    public ResponseEntity<NegocioResponse> crear(@Valid @RequestBody NegocioRequest datos,
                                                 @AuthenticationPrincipal DatosDelToken quien) {
        NegocioResponse creado = servicio.crear(datos, quien);
        URI ubicacion = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(creado.id()).toUri();
        return ResponseEntity.created(ubicacion).body(creado);
    }

    @GetMapping
    public List<NegocioResponse> listar() {
        return servicio.listar();
    }

    @GetMapping("/{id}")
    public NegocioResponse obtener(@PathVariable Long id) {
        return servicio.obtener(id);
    }

    @SecurityRequirement(name = OpenApiConfig.ESQUEMA_BEARER)
    @PutMapping("/{id}")
    public NegocioResponse actualizar(@PathVariable Long id, @Valid @RequestBody NegocioRequest datos,
                                      @AuthenticationPrincipal DatosDelToken quien) {
        return servicio.actualizar(id, datos, quien);
    }

    @SecurityRequirement(name = OpenApiConfig.ESQUEMA_BEARER)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> eliminar(@PathVariable Long id,
                                         @AuthenticationPrincipal DatosDelToken quien) {
        servicio.eliminar(id, quien);
        return ResponseEntity.noContent().build();
    }

}
