package com.reservas.api.auth;

import com.reservas.api.limite.Limitador;
import com.reservas.api.limite.LimitadorDePeticiones;
import com.reservas.api.limite.LimitadorEnRedis;
import com.reservas.api.limite.LimiteDePeticionesFilter;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.time.Clock;

@Configuration
public class SeguridadConfig {

    @Bean
    SecurityFilterChain cadenaDeFiltros(
            HttpSecurity http, JwtService jwt, RespuestasDeSeguridad respuestas, Clock reloj,
            StringRedisTemplate redis,
            @Value("${app.limite.credenciales-por-minuto}") int credencialesPorMinuto,
            @Value("${app.limite.renovacion-por-minuto}") int renovacionPorMinuto,
            @Value("${app.limite.general-por-minuto}") int generalPorMinuto,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolvedor) throws Exception {
        var limite = new LimiteDePeticionesFilter(
                limitador(redis, "credenciales", credencialesPorMinuto, reloj),
                limitador(redis, "renovacion", renovacionPorMinuto, reloj),
                limitador(redis, "general", generalPorMinuto, reloj),
                resolvedor);
        return http
                // Sin sesión en el servidor: cada petición trae su token
                .sessionManagement(sesion -> sesion.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // CSRF protege sesiones con cookies; con tokens en una cabecera no aplica
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(errores -> errores
                        .authenticationEntryPoint(respuestas)
                        .accessDeniedHandler(respuestas))
                .authorizeHttpRequests(rutas -> rutas
                        // Reenvío interno de Spring a /error cuando ocurre un fallo
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/auth/*").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        // Reservas van antes que /negocios/**; sobre la colección solo POST es para cualquier autenticado
                        .requestMatchers(HttpMethod.POST, "/negocios/*/reservas").authenticated()
                        .requestMatchers("/negocios/*/reservas").hasAnyRole("NEGOCIO", "ADMIN")
                        .requestMatchers("/negocios/*/reservas/**").authenticated()
                        // Consulta pública del catálogo y de la disponibilidad
                        .requestMatchers(HttpMethod.GET,
                                "/negocios", "/negocios/*",
                                "/negocios/*/servicios", "/negocios/*/servicios/*",
                                "/negocios/*/recursos", "/negocios/*/recursos/*",
                                "/negocios/*/horarios", "/negocios/*/horarios/*",
                                "/negocios/*/recursos/*/disponibilidad").permitAll()
                        // Gestión de negocios, servicios, recursos y horarios
                        .requestMatchers("/negocios", "/negocios/**").hasAnyRole("NEGOCIO", "ADMIN")
                        // Cerrado por defecto: cualquier otra ruta exige estar autenticado
                        .anyRequest().authenticated())
                // No es un @Component a propósito: así Spring no lo registra además como filtro suelto
                .addFilterBefore(new JwtAuthenticationFilter(jwt), UsernamePasswordAuthenticationFilter.class)
                // Antes que el resto: una petición que excede el cupo no debe gastar más trabajo
                .addFilterBefore(limite, JwtAuthenticationFilter.class)
                .build();
    }

    // Contadores compartidos entre instancias; si Redis falla, cada instancia cuenta por su lado
    private static Limitador limitador(StringRedisTemplate redis, String nombre, int porMinuto, Clock reloj) {
        return new LimitadorEnRedis(redis, nombre, porMinuto, reloj, new LimitadorDePeticiones(porMinuto, reloj));
    }

}
