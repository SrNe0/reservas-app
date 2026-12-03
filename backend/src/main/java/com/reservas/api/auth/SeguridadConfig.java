package com.reservas.api.auth;

import com.reservas.api.limite.LimitadorDePeticiones;
import com.reservas.api.limite.LimiteDePeticionesFilter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.time.Clock;

@Configuration
public class SeguridadConfig {

    /**
     * Por ahora deja pasar todas las peticiones: el filtro identifica al usuario pero ningún endpoint
     * lo exige todavía. Cada ruta se irá cerrando por rol más adelante (#32).
     */
    @Bean
    SecurityFilterChain cadenaDeFiltros(
            HttpSecurity http, JwtService jwt, Clock reloj,
            @Value("${app.limite.credenciales-por-minuto}") int credencialesPorMinuto,
            @Value("${app.limite.general-por-minuto}") int generalPorMinuto,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errores) throws Exception {
        var limite = new LimiteDePeticionesFilter(
                new LimitadorDePeticiones(credencialesPorMinuto, reloj),
                new LimitadorDePeticiones(generalPorMinuto, reloj),
                errores);
        return http
                // Sin sesión en el servidor: cada petición trae su token
                .sessionManagement(sesion -> sesion.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // CSRF protege sesiones con cookies; con tokens en una cabecera no aplica
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(rutas -> rutas.anyRequest().permitAll())
                // No es un @Component a propósito: así Spring no lo registra además como filtro suelto
                .addFilterBefore(new JwtAuthenticationFilter(jwt), UsernamePasswordAuthenticationFilter.class)
                // Antes que el resto: una petición que excede el cupo no debe gastar más trabajo
                .addFilterBefore(limite, JwtAuthenticationFilter.class)
                .build();
    }

}
