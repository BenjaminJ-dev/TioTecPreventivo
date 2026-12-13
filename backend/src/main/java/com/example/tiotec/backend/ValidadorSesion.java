package com.example.tiotec.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.resource.introspection.BadOpaqueTokenException;
import org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthentication;
import org.springframework.web.server.ResponseStatusException;

@Component
public class ValidadorSesion implements OpaqueTokenIntrospector {
    private static final Set<String> ROLES = Set.of("USUARIO", "SUPERVISOR", "ESPECIALISTA", "ADMINISTRADOR");
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(1))
            .proxy(HttpClient.Builder.NO_PROXY)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final ObjectMapper json;
    private final URI destino;
    private final String credencial;

    public ValidadorSesion(ObjectMapper json, @Value("${TIOTEC_INTERNAL_TOKEN}") String credencial,
                           @Value("${tiotec.usuarios.puerto:8081}") int puerto) {
        if (!credencial.matches("[!-~]{32,}")) {
            throw new IllegalArgumentException("Configura TIOTEC_INTERNAL_TOKEN con al menos 32 caracteres.");
        }
        this.json = json;
        this.credencial = credencial;
        this.destino = URI.create("http://127.0.0.1:" + puerto + "/internal/v1/sesiones/validar");
    }

    @Override
    public OAuth2AuthenticatedPrincipal introspect(String token) {
        return principal(consultar(HttpRequest.newBuilder(destino).POST(HttpRequest.BodyPublishers.noBody()), token));
    }

    public record Asignado(UUID id, String nombre) {}

    public List<Asignado> asignados(BearerTokenAuthentication sesion) {
        var uri = destino.resolve("/internal/v1/supervision/me/asignados");
        try {
            var datos = consultar(HttpRequest.newBuilder(uri).GET(), sesion.getToken().getTokenValue());
            if (!sesion.getName().equals(datos.path("supervisorId").asText()) || !datos.path("usuarios").isArray()) {
                throw noDisponible();
            }
            var lista = new java.util.ArrayList<Asignado>();
            for (var usuario : datos.get("usuarios")) {
                if (!usuario.path("nombre").isTextual() || usuario.get("nombre").asText().isBlank()) {
                    throw noDisponible();
                }
                lista.add(new Asignado(UUID.fromString(usuario.path("id").asText()), usuario.get("nombre").asText()));
            }
            return lista;
        } catch (BadOpaqueTokenException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        } catch (OAuth2AuthenticationException | IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private JsonNode consultar(HttpRequest.Builder peticion, String token) {
        var solicitud = peticion
                .timeout(Duration.ofSeconds(3))
                .header("Authorization", "Bearer " + token)
                .header("X-TioTec-Internal-Token", credencial)
                .build();
        try {
            var respuesta = http.send(solicitud, HttpResponse.BodyHandlers.ofByteArray());
            if (respuesta.statusCode() == 401) {
                throw new BadOpaqueTokenException("Sesión inválida.");
            }
            // Un 403 interno indica un problema de credenciales entre servicios.
            if (respuesta.statusCode() != 200) throw noDisponible();
            return json.readTree(respuesta.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw noDisponible();
        } catch (IOException | IllegalArgumentException ex) {
            throw noDisponible();
        }
    }

    private OAuth2AuthenticatedPrincipal principal(JsonNode datos) {
        if (!datos.path("activo").isBoolean() || !datos.path("id").isTextual()
                || !datos.path("rol").isTextual() || !ROLES.contains(datos.get("rol").textValue())) {
            throw noDisponible();
        }
        if (!datos.get("activo").booleanValue()) {
            throw new BadOpaqueTokenException("Sesión inválida.");
        }
        String id = UUID.fromString(datos.get("id").textValue()).toString();
        String rol = datos.get("rol").textValue();
        return new DefaultOAuth2AuthenticatedPrincipal(id, Map.of("sub", id, "rol", rol),
                List.of(new SimpleGrantedAuthority("ROLE_" + rol)));
    }

    private OAuth2AuthenticationException noDisponible() {
        return new OAuth2AuthenticationException(new OAuth2Error("temporarily_unavailable"));
    }
}
