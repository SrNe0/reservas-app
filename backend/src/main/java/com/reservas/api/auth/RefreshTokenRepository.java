package com.reservas.api.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    // Devuelve solo el id del dueño, sin cargar la entidad: así, después de bloquear al usuario,
    // el token se lee fresco de la base y no desde la caché de la transacción
    @Query("select t.usuarioId from RefreshToken t where t.tokenHash = :hash")
    Optional<Long> buscarUsuarioIdPorHash(@Param("hash") String hash);

    // También sin cargar la entidad, por la misma razón: se consulta antes de bloquear al usuario
    @Query("select t.familia from RefreshToken t where t.tokenHash = :hash")
    Optional<UUID> buscarFamiliaPorHash(@Param("hash") String hash);

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Modifying
    @Query("update RefreshToken t set t.revocadoEn = :ahora "
            + "where t.familia = :familia and t.revocadoEn is null")
    int revocarFamilia(@Param("familia") UUID familia, @Param("ahora") Instant ahora);

}
