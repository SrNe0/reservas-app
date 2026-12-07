package com.reservas.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RedisConexionTests {

    @Autowired
    private StringRedisTemplate redis;

    @Test
    void guardaYLeeUnValorConCaducidad() {
        redis.opsForValue().set("prueba:conexion", "hola", Duration.ofMinutes(1));

        assertThat(redis.opsForValue().get("prueba:conexion")).isEqualTo("hola");
        assertThat(redis.getExpire("prueba:conexion")).isPositive();
    }

}
