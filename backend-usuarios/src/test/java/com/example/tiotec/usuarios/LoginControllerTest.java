package com.example.tiotec.usuarios;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

class LoginControllerTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient CLIENTE = HttpClient.newHttpClient();
    private static final String CLAVE = " " + UUID.randomUUID() + " ";
    private static final String CORREO = "maria@example.org";
    private static ServletWebServerApplicationContext contexto;
    private static URI auth;
    private static String id;

    @BeforeAll
    static void iniciar(@TempDir Path directorio) throws Exception {
        contexto = (ServletWebServerApplicationContext) SpringApplication.run(UsuariosApplication.class,
                "--server.port=0", ClaveJwtPrueba.argumento(), ClaveJwtPrueba.argumentoInterno(),
                "--TIOTEC_ADMIN_INICIAL_ID=",
                "--spring.datasource.url=jdbc:h2:file:" + directorio.resolve("usuarios"));
        auth = URI.create("http://127.0.0.1:" + contexto.getWebServer().getPort() + "/api/v1/auth/");
        id = post("registro", Map.of("nombre", "María", "apellido", "Pérez",
                "correo", CORREO, "contrasena", CLAVE), 201).required("id").asText();
    }

    @AfterAll
    static void detener() {
        if (contexto != null) contexto.close();
    }

    private static JsonNode post(String ruta, Map<String, String> datos, int estado) throws Exception {
        var solicitud = HttpRequest.newBuilder(auth.resolve(ruta))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(datos))).build();
        var respuesta = CLIENTE.send(solicitud, HttpResponse.BodyHandlers.ofString());
        assertEquals(estado, respuesta.statusCode());
        return JSON.readTree(respuesta.body());
    }

    @Test
    void normalizaCorreoYFirmaElTokenConElRolPersistido() throws Exception {
        var sesion = post("login", Map.of("correo", " " + CORREO.toUpperCase(Locale.ROOT) + " ",
                "contraseña", CLAVE, "rol", "ADMINISTRADOR"), 200);
        var token = NimbusJwtDecoder.withSecretKey(ClaveJwtPrueba.clave()).build()
                .decode(sesion.required("token").asText());
        assertEquals(id, token.getSubject());
        assertEquals("USUARIO", token.getClaimAsString("rol"));
        assertEquals(Duration.ofHours(1), Duration.between(token.getIssuedAt(), token.getExpiresAt()));
    }

    @Test
    void devuelveSoloPerfilPublicoYTokenSinHash() throws Exception {
        var sesion = post("login", Map.of("correo", CORREO, "contrasena", CLAVE), 200);
        assertEquals(2, sesion.size());
        assertEquals(JSON.valueToTree(Map.of("id", id, "nombre", "María", "correo", CORREO,
                "rol", "USUARIO")), sesion.required("usuario"));
        var token = NimbusJwtDecoder.withSecretKey(ClaveJwtPrueba.clave()).build()
                .decode(sesion.required("token").asText());
        assertEquals(Set.of("iss", "sub", "rol", "ver", "iat", "exp"), token.getClaims().keySet());
    }

    @Test
    void rechazaContrasenaIncorrecta() throws Exception {
        comprobarRechazo(CORREO, CLAVE.strip());
    }

    @Test
    void rechazaCorreoInexistenteConElMismoMensaje() throws Exception {
        comprobarRechazo("otro@example.org", CLAVE);
    }

    private void comprobarRechazo(String correo, String clave) throws Exception {
        var error = post("login", Map.of("correo", correo, "contrasena", clave), 401);
        assertEquals(JSON.createObjectNode().put("error", "Correo o contraseña incorrectos."), error);
    }
}
