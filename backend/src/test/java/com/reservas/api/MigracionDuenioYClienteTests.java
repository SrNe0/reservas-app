package com.reservas.api;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/** La migración V7 sobre una base que ya tenía datos de antes de los usuarios. Sin Spring. */
class MigracionDuenioYClienteTests {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    private static DriverManagerDataSource datos;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void arrancar() {
        POSTGRES.start();
        datos = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(datos);
    }

    @AfterAll
    static void parar() {
        POSTGRES.stop();
    }

    @BeforeEach
    void dejarLaBaseEnLaVersion6() {
        flyway("6").clean();
        flyway("6").migrate();
    }

    @Test
    void asignaLasFilasSinDuenioNiClienteALaCuentaHeredada() {
        long negocio = id("INSERT INTO negocio (nombre, zona_horaria) VALUES ('Antiguo', 'UTC') RETURNING id");
        long servicio = id("INSERT INTO servicio (negocio_id, nombre, duracion_min, precio) "
                + "VALUES (" + negocio + ", 'Corte', 30, 10) RETURNING id");
        long recurso = id("INSERT INTO recurso (negocio_id, nombre) VALUES (" + negocio + ", 'Silla') RETURNING id");
        jdbc.update("INSERT INTO reserva (negocio_id, servicio_id, recurso_id, inicio, fin, precio) "
                + "VALUES (?, ?, ?, '2030-01-01 10:00+00', '2030-01-01 10:30+00', 10)", negocio, servicio, recurso);

        flyway("7").migrate();

        long heredada = id("SELECT id FROM usuario WHERE email = 'cuenta-heredada'");
        assertThat(id("SELECT propietario_id FROM negocio")).isEqualTo(heredada);
        assertThat(id("SELECT cliente_id FROM reserva")).isEqualTo(heredada);
    }

    @Test
    void enUnaBaseSinDatosHuerfanosNoCreaNingunaCuenta() {
        flyway("7").migrate();

        assertThat(id("SELECT count(*) FROM usuario")).isZero();
    }

    @Test
    void noTocaLoQueYaTeniaDuenio() {
        long duenio = id("INSERT INTO usuario (email, password_hash, nombre, rol) "
                + "VALUES ('ana@ejemplo.com', 'hash', 'Ana', 'NEGOCIO') RETURNING id");
        jdbc.update("INSERT INTO negocio (nombre, zona_horaria, propietario_id) VALUES ('Propio', 'UTC', ?)", duenio);

        flyway("7").migrate();

        assertThat(id("SELECT propietario_id FROM negocio")).isEqualTo(duenio);
        assertThat(id("SELECT count(*) FROM usuario")).isEqualTo(1);
    }

    private static Flyway flyway(String version) {
        return Flyway.configure()
                .dataSource(datos)
                .target(MigrationVersion.fromVersion(version))
                .cleanDisabled(false)
                .load();
    }

    private static long id(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

}
