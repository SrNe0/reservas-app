package com.reservas.api.negocio;

import com.reservas.api.auth.DatosDelToken;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.time.Instant;

@Entity
@Table(name = "negocio")
public class Negocio {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String nombre;

    private String descripcion;

    @Column(name = "propietario_id", nullable = false, updatable = false)
    private Long propietarioId;

    @Column(name = "zona_horaria", nullable = false)
    private String zonaHoraria;

    @Generated(event = EventType.INSERT)
    @Column(name = "creado_en", nullable = false, insertable = false, updatable = false)
    private Instant creadoEn;

    // JPA necesita un constructor sin argumentos
    protected Negocio() {
    }

    public Negocio(String nombre, String descripcion, String zonaHoraria, Long propietarioId) {
        this.nombre = nombre;
        this.descripcion = descripcion;
        this.zonaHoraria = zonaHoraria;
        this.propietarioId = propietarioId;
    }

    /** El propietario gestiona su negocio; un ADMIN, cualquiera. */
    public boolean loGestiona(DatosDelToken quien) {
        return quien.esAdmin() || propietarioId.equals(quien.usuarioId());
    }

    public void actualizar(String nombre, String descripcion, String zonaHoraria) {
        this.nombre = nombre;
        this.descripcion = descripcion;
        this.zonaHoraria = zonaHoraria;
    }

    public Long getId() {
        return id;
    }

    public String getNombre() {
        return nombre;
    }

    public String getDescripcion() {
        return descripcion;
    }

    public Long getPropietarioId() {
        return propietarioId;
    }

    public String getZonaHoraria() {
        return zonaHoraria;
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }

}
