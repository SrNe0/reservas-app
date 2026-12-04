package com.reservas.api.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refresh_token")
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "usuario_id", nullable = false, updatable = false)
    private Long usuarioId;

    @Column(name = "token_hash", nullable = false, updatable = false)
    private String tokenHash;

    @Column(nullable = false, updatable = false)
    private UUID familia;

    @Column(name = "expira_en", nullable = false, updatable = false)
    private Instant expiraEn;

    @Column(name = "revocado_en")
    private Instant revocadoEn;

    protected RefreshToken() {
    }

    public RefreshToken(Long usuarioId, String tokenHash, UUID familia, Instant expiraEn) {
        this.usuarioId = usuarioId;
        this.tokenHash = tokenHash;
        this.familia = familia;
        this.expiraEn = expiraEn;
    }

    public void revocar(Instant ahora) {
        this.revocadoEn = ahora;
    }

    public boolean estaRevocado() {
        return revocadoEn != null;
    }

    public boolean haCaducado(Instant ahora) {
        return !expiraEn.isAfter(ahora);
    }

    public Long getUsuarioId() {
        return usuarioId;
    }

    public UUID getFamilia() {
        return familia;
    }

}
