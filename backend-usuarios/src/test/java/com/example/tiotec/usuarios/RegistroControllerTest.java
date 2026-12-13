package com.example.tiotec.usuarios;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class RegistroControllerTest {
    private static final HttpClient CLIENTE = HttpClient.newHttpClient();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static ServletWebServerApplicationContext contexto;
    private static JdbcClient jdbc;
    private static URI registro;

    @BeforeAll
    static void iniciar(@TempDir Path directorio) {
        contexto = (ServletWebServerApplicationContext) SpringApplication.run(UsuariosApplication.class,
                "--server.port=0",
                ClaveJwtPrueba.argumento(), ClaveJwtPrueba.argumentoInterno(),
                "--TIOTEC_ADMIN_INICIAL_ID=",
                "--spring.datasource.url=jdbc:h2:file:" + directorio.resolve("usuarios"));
        jdbc = contexto.getBean(JdbcClient.class);
        registro = URI.create("http://127.0.0.1:" + contexto.getWebServer().getPort() + "/api/v1/auth/registro");
    }

    @AfterAll
    static void detener() {
        if (contexto != null) contexto.close();
    }

    private ObjectNode solicitud() {
        return JSON.createObjectNode()
                .put("nombre", "  María   José ")
                .put("apellido", " Pérez-García ")
                .put("correo", UUID.randomUUID() + "@example.org")
                .put("contrasena", UUID.randomUUID().toString());
    }

    private JsonNode enviar(ObjectNode datos, int estado) throws Exception {
        var peticion = HttpRequest.newBuilder(registro)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(datos.toString())).build();
        var respuesta = CLIENTE.send(peticion, HttpResponse.BodyHandlers.ofString());
        assertEquals(estado, respuesta.statusCode());
        return JSON.readTree(respuesta.body());
    }

    @Test
    void registraYDevuelveSoloDatosPublicosNormalizados() throws Exception {
        var datos = solicitud().put("correo", "  Maria@EXAMPLE.ORG ");
        var usuario = enviar(datos, 201);
        assertEquals(5, usuario.size());
        UUID.fromString(usuario.required("id").asText());
        assertEquals("María José", usuario.required("nombre").asText());
        assertEquals("Pérez-García", usuario.required("apellido").asText());
        assertEquals("maria@example.org", usuario.required("correo").asText());
        assertEquals("USUARIO", usuario.required("rol").asText());
    }

    @Test
    void rechazaCorreoDuplicadoInclusoConMayusculasYEspacios() throws Exception {
        enviar(solicitud().put("correo", "duplicado@example.org"), 201);
        var error = enviar(solicitud().put("correo", " DUPLICADO@example.org "), 409);
        assertEquals("El correo ya está registrado.", error.required("error").asText());
        assertEquals(1, jdbc.sql("SELECT COUNT(*) FROM usuarios WHERE correo = 'duplicado@example.org'")
                .query(Integer.class).single());
    }

    @Test
    void persisteElRolUsuarioPorDefecto() throws Exception {
        var datos = solicitud();
        var usuario = enviar(datos, 201);
        String rol = jdbc.sql("""
                SELECT r.nombre FROM usuarios u JOIN roles r ON r.id = u.rol_id
                WHERE u.id = ? AND u.correo = ?
                """).params(UUID.fromString(usuario.get("id").asText()), datos.get("correo").asText())
                .query(String.class).single();
        assertEquals("USUARIO", rol);
    }

    @Test
    void guardaBCryptSinModificarLaClaveNiExponerla() throws Exception {
        String clave = " " + UUID.randomUUID() + " ";
        var datos = solicitud();
        datos.remove("contrasena");
        var usuario = enviar(datos.put("contraseña", clave), 201);
        String hash = jdbc.sql("SELECT password_hash FROM usuarios WHERE correo = ?")
                .param(datos.get("correo").asText()).query(String.class).single();
        assertTrue(new BCryptPasswordEncoder().matches(clave, hash));
        assertFalse(usuario.toString().contains(hash));
        assertFalse(usuario.toString().contains(clave));
    }

    @ParameterizedTest
    @ValueSource(strings = {"rol", "rol_id", "rolId", "roles", "role"})
    void rechazaLaSeleccionDeRolSinCrearLaCuenta(String campo) throws Exception {
        var datos = solicitud().put(campo, "ADMINISTRADOR");
        assertTrue(enviar(datos, 400).required("error").asText().contains("rol"));
        assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM usuarios WHERE correo = ?")
                .param(datos.get("correo").asText()).query(Integer.class).single());
    }

    @Test
    void informaLosCamposInvalidosSinRepetirSusValores() throws Exception {
        var datos = solicitud().put("nombre", "  ").put("apellido", 123)
                .put("correo", "sin-arroba").put("contrasena", "ñ".repeat(37));
        var errores = enviar(datos, 400).required("errores");
        for (String campo : List.of("nombre", "apellido", "correo", "contrasena")) {
            assertFalse(errores.required(campo).asText().isBlank());
        }
        assertFalse(errores.toString().contains(datos.get("contrasena").asText()));
    }

    @Test
    void exigeLosCuatroCamposYUnaClaveDeAlMenosOchoCaracteres() throws Exception {
        assertEquals(4, enviar(JSON.createObjectNode(), 400).required("errores").size());
        assertTrue(enviar(solicitud().put("contrasena", "x".repeat(7)), 400)
                .required("errores").has("contrasena"));
    }
}
