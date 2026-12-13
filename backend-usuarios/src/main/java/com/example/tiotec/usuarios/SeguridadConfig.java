package com.example.tiotec.usuarios;

import jakarta.servlet.DispatcherType;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SeguridadConfig {
    @Bean
    SecretKey claveJwt(@Value("${TIOTEC_JWT_SECRET}") String secreto) {
        byte[] clave = Base64.getDecoder().decode(secreto);
        if (clave.length < 32) {
            throw new IllegalArgumentException("TIOTEC_JWT_SECRET requiere al menos 32 bytes en Base64.");
        }
        return new SecretKeySpec(clave, "HmacSHA256");
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey clave) {
        var decoder = NimbusJwtDecoder.withSecretKey(clave).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ZERO),
                new JwtClaimValidator<Instant>("exp", fecha -> fecha != null && fecha.isAfter(Instant.now())),
                new JwtClaimValidator<String>("iss", TokenService.EMISOR::equals)));
        return decoder;
    }

    @Bean
    SecurityFilterChain seguridad(HttpSecurity http, UsuariosService usuarios) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(rutas -> rutas
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST, "/internal/v1/sesiones/validar").authenticated()
                        .requestMatchers(HttpMethod.GET, "/internal/v1/supervision/me/asignados").hasRole("SUPERVISOR")
                        .requestMatchers(HttpMethod.GET, "/api/v1/roles").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/registro", "/api/v1/auth/login",
                                "/api/v1/auth/recuperar", "/api/v1/auth/restablecer").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/usuarios/me").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/usuarios/me").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/usuarios", "/api/v1/usuarios/{id}",
                                "/api/v1/asignaciones").hasRole("ADMINISTRADOR")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/usuarios/{id}/rol",
                                "/api/v1/usuarios/{id}/estado").hasRole("ADMINISTRADOR")
                        .requestMatchers(HttpMethod.POST, "/api/v1/asignaciones").hasRole("ADMINISTRADOR")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/asignaciones/{id}").hasRole("ADMINISTRADOR")
                        .requestMatchers(HttpMethod.GET, "/api/v1/supervision/me/usuarios").hasRole("SUPERVISOR")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(token -> {
                    UUID id;
                    try {
                        id = UUID.fromString(token.getSubject());
                    } catch (IllegalArgumentException | NullPointerException ex) {
                        throw new InvalidBearerTokenException("Identificador de usuario inválido.");
                    }
                    // Los cambios de rol deben aplicarse incluso a tokens emitidos antes del cambio.
                    // Los JWT emitidos antes de incorporar la versión pertenecen a la versión inicial.
                    Object version = token.getClaims().getOrDefault("ver", 0L);
                    if (!(version instanceof Number numero)) {
                        throw new InvalidBearerTokenException("Versión inválida.");
                    }
                    Usuario usuario = usuarios.buscarSesion(id, numero.longValue())
                            .orElseThrow(() -> new InvalidBearerTokenException("Sesión inválida."));
                    var autoridad = new SimpleGrantedAuthority("ROLE_" + usuario.rol());
                    return UsernamePasswordAuthenticationToken.authenticated(usuario, null, List.of(autoridad));
                })))
                .build();
    }
}
