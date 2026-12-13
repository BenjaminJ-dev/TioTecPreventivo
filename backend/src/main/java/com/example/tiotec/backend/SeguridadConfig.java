package com.example.tiotec.backend;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SeguridadConfig {
    @Bean
    SecurityFilterChain seguridad(HttpSecurity http, ValidadorSesion sesiones) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(rutas -> rutas
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/supervision/me/progreso",
                                "/api/v1/supervision/me/usuarios/{usuarioId}/progreso").hasRole("SUPERVISOR")
                        .requestMatchers(HttpMethod.GET, "/api/v1/evaluaciones/me",
                                "/api/v1/acciones-preventivas/me", "/api/v1/acciones-preventivas/me/{id}")
                                .hasRole("USUARIO")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/evaluaciones/me/respuestas/{preguntaId}",
                                "/api/v1/acciones-preventivas/me/{id}").hasRole("USUARIO")
                        .requestMatchers(HttpMethod.POST, "/api/v1/acciones-preventivas/me").hasRole("USUARIO")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/acciones-preventivas/me/{id}").hasRole("USUARIO")
                        .requestMatchers(HttpMethod.GET, "/api/v1/preguntas").hasAnyRole("USUARIO", "ESPECIALISTA")
                        .requestMatchers(HttpMethod.POST, "/api/v1/preguntas", "/api/v1/recomendaciones").hasRole("ESPECIALISTA")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/preguntas/{id}", "/api/v1/recomendaciones/{id}")
                                .hasRole("ESPECIALISTA")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/preguntas/{id}", "/api/v1/recomendaciones/{id}")
                                .hasRole("ESPECIALISTA")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth
                        .opaqueToken(config -> config.introspector(sesiones))
                        .authenticationEntryPoint((request, response, error) -> {
                            if (error instanceof OAuth2AuthenticationException fallo
                                    && "temporarily_unavailable".equals(fallo.getError().getErrorCode())) {
                                response.setStatus(503);
                            } else {
                                response.setHeader("WWW-Authenticate", "Bearer");
                                response.setStatus(401);
                            }
                        }))
                .build();
    }
}
