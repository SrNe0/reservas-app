package com.reservas.api.auth;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class SeguridadConfig {

    @Bean
    SecurityFilterChain cadenaDeFiltros(HttpSecurity http, JwtService jwt,
                                        RespuestasDeSeguridad respuestas) throws Exception {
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
                .build();
    }

}
