package com.example.tiotec.usuarios;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class RecuperacionTest {
    private static final HttpClient CLIENTE = HttpClient.newHttpClient();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ORIGINAL = UUID.randomUUID().toString();
    private static final String NUEVA = UUID.randomUUID().toString();
    private static final LinkedBlockingQueue<SimpleMailMessage> BUZON = new LinkedBlockingQueue<>();
    private static ServletWebServerApplicationContext contexto;
    private static JdbcClient jdbc;
    private static URI api;
    private String correo;

    @BeforeAll
    static void iniciar(@TempDir Path directorio) {
        var app = new SpringApplication(UsuariosApplication.class);
        app.addInitializers(ctx -> ctx.getBeanFactory().registerSingleton("correoSimulado", new JavaMailSenderImpl() {
            @Override
            public void send(SimpleMailMessage mensaje) {
                BUZON.add(mensaje);
            }
        }));
        contexto = (ServletWebServerApplicationContext) app.run("--server.port=0", ClaveJwtPrueba.argumento(),
                ClaveJwtPrueba.argumentoInterno(),
                "--TIOTEC_ADMIN_INICIAL_ID=", "--TIOTEC_MAIL_FROM=tiotec@example.org",
                "--spring.task.execution.pool.core-size=1", "--spring.task.execution.pool.max-size=1",
                "--spring.datasource.url=jdbc:h2:file:" + directorio.resolve("usuarios"));
        jdbc = contexto.getBean(JdbcClient.class);
        api = URI.create("http://127.0.0.1:" + contexto.getWebServer().getPort() + "/api/v1/");
    }

    @AfterAll
    static void detener() {
        if (contexto != null) contexto.close();
    }

    @BeforeEach
    void preparar() throws Exception {
        correo = registrar();
    }

    private String registrar() throws Exception {
        String direccion = UUID.randomUUID() + "@example.org";
        post("registro", Map.of("nombre", "Ana", "apellido", "Díaz", "correo", direccion,
                "contrasena", ORIGINAL), 201);
        return direccion;
    }

    private HttpRequest solicitud(String ruta, Map<String, String> datos) throws Exception {
        return HttpRequest.newBuilder(api.resolve("auth/" + ruta))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(datos))).build();
    }

    private JsonNode post(String ruta, Map<String, String> datos, int estado) throws Exception {
        var respuesta = CLIENTE.send(solicitud(ruta, datos), HttpResponse.BodyHandlers.ofString());
        assertEquals(estado, respuesta.statusCode());
        return JSON.readTree(respuesta.body());
    }

    private String login(String direccion, String clave) throws Exception {
        return post("login", Map.of("correo", direccion, "contrasena", clave), 200).required("token").asText();
    }

    private int perfil(String jwt) throws Exception {
        var peticion = HttpRequest.newBuilder(api.resolve("usuarios/me"))
                .header("Authorization", "Bearer " + jwt).GET().build();
        return CLIENTE.send(peticion, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private String solicitar() throws Exception {
        var respuesta = post("recuperar", Map.of("correo", " " + correo.toUpperCase(java.util.Locale.ROOT) + " "), 202);
        var mensaje = BUZON.poll(5, TimeUnit.SECONDS);
        assertNotNull(mensaje);
        assertArrayEquals(new String[]{correo}, mensaje.getTo());
        String token = mensaje.getText().lines().filter(linea -> linea.matches("[A-Za-z0-9_-]{43}"))
                .findFirst().orElseThrow();
        assertFalse(respuesta.toString().contains(token));
        assertFalse(respuesta.toString().contains(correo));
        return token;
    }

    private JsonNode cambiar(String token, int estado) throws Exception {
        return post("restablecer", Map.of("token", token, "nuevaContrasena", NUEVA), estado);
    }

    @Test
    void correoDesconocidoRecibeLaMismaRespuestaSinEnvio() throws Exception {
        var desconocido = post("recuperar", Map.of("correo", "desconocido@example.org"), 202);
        var conocido = post("recuperar", Map.of("correo", correo), 202);
        contexto.getBean("applicationTaskExecutor", ThreadPoolTaskExecutor.class)
                .submit(() -> {}).get(5, TimeUnit.SECONDS);
        assertEquals(conocido, desconocido);
        assertEquals(1, BUZON.size());
        assertArrayEquals(new String[]{correo}, BUZON.remove().getTo());
    }

    @Test
    void guardaSoloHashYReemplazaElCodigoAnterior() throws Exception {
        String primero = solicitar();
        String segundo = solicitar();
        byte[] guardado = jdbc.sql("SELECT recuperacion_hash FROM usuarios WHERE correo = ?")
                .param(correo).query((rs, fila) -> rs.getBytes(1)).single();
        assertTrue(MessageDigest.isEqual(guardado, MessageDigest.getInstance("SHA-256")
                .digest(segundo.getBytes(StandardCharsets.US_ASCII))));
        cambiar(primero, 400);
        cambiar(segundo, 200);
    }

    @Test
    void rechazaVencidoSinCambiarLaClave() throws Exception {
        String codigo = solicitar();
        jdbc.sql("UPDATE usuarios SET recuperacion_expira = DATEADD('MINUTE', -1, CURRENT_TIMESTAMP) WHERE correo = ?")
                .param(correo).update();
        assertEquals(cambiar("invalido", 400), cambiar(codigo, 400));
        login(correo, ORIGINAL);
    }

    @Test
    void rechazaReutilizacionYConservaElCodigoSiLaClaveEsInvalida() throws Exception {
        String codigo = solicitar();
        post("restablecer", Map.of("token", codigo, "nuevaContrasena", "x"), 400);
        cambiar(codigo, 200);
        cambiar(codigo, 400);
    }

    @Test
    void cambiaBCryptYRevocaSoloLosJwtDeLaCuenta() throws Exception {
        String otro = login(registrar(), ORIGINAL);
        String anterior = login(correo, ORIGINAL);
        assertEquals(200, perfil(anterior));
        cambiar(solicitar(), 200);
        assertEquals(401, perfil(anterior));
        assertEquals(200, perfil(otro));
        post("login", Map.of("correo", correo, "contrasena", ORIGINAL), 401);
        assertEquals(200, perfil(login(correo, NUEVA)));
        String hash = jdbc.sql("SELECT password_hash FROM usuarios WHERE correo = ?")
                .param(correo).query(String.class).single();
        assertTrue(new BCryptPasswordEncoder().matches(NUEVA, hash));
    }

    @Test
    void soloUnRestablecimientoSimultaneoTieneExito() throws Exception {
        var peticion = solicitud("restablecer", Map.of("token", solicitar(), "nuevaContrasena", NUEVA));
        var primero = CLIENTE.sendAsync(peticion, HttpResponse.BodyHandlers.discarding());
        var segundo = CLIENTE.sendAsync(peticion, HttpResponse.BodyHandlers.discarding());
        var estados = List.of(primero.join().statusCode(), segundo.join().statusCode());
        assertEquals(List.of(200, 400), estados.stream().sorted().toList());
    }
}
