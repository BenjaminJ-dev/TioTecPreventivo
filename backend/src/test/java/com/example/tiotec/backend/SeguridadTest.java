package com.example.tiotec.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SeguridadTest {
    private static final String INTERNO = UUID.randomUUID().toString();
    private static final String JWT = UUID.randomUUID().toString();
    private static final UUID ID = UUID.randomUUID();
    private static final String OTRO_JWT = UUID.randomUUID().toString();
    private static final UUID OTRO_ID = UUID.randomUUID();
    private static final Map<String, UUID> SESIONES = Map.of("Bearer " + JWT, ID, "Bearer " + OTRO_JWT, OTRO_ID);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String EVALUACION = "evaluaciones/me";
    private static final String ACCIONES = "acciones-preventivas/me";
    private static final String PROGRESO = "supervision/me/progreso";
    private static final String DETALLE = "supervision/me/usuarios/";
    private static final UUID ANA = UUID.randomUUID();
    private static final UUID LUIS = UUID.randomUUID();
    private static volatile int estadoAsignados;
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final AtomicInteger CONSULTAS = new AtomicInteger();
    private static HttpServer usuarios;
    private static ConfigurableApplicationContext backend;
    private static URI api;
    private static volatile String rol;
    private static volatile int estado;

    @BeforeAll
    static void iniciar(@TempDir Path directorio) throws Exception {
        usuarios = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        usuarios.createContext("/internal/v1/sesiones/validar", intercambio -> {
            try (intercambio) {
                CONSULTAS.incrementAndGet();
                var headers = intercambio.getRequestHeaders();
                if (!intercambio.getRequestMethod().equals("POST")
                        || !INTERNO.equals(headers.getFirst("X-TioTec-Internal-Token"))) {
                    intercambio.sendResponseHeaders(403, -1);
                } else if (!SESIONES.containsKey(headers.getFirst("Authorization"))) {
                    intercambio.sendResponseHeaders(401, -1);
                } else {
                    UUID cuenta = SESIONES.get(headers.getFirst("Authorization"));
                    byte[] cuerpo = """
                            {"id":"%s","rol":"%s","activo":true}
                            """.formatted(cuenta, rol).getBytes(StandardCharsets.UTF_8);
                    intercambio.sendResponseHeaders(estado, cuerpo.length);
                    intercambio.getResponseBody().write(cuerpo);
                }
            }
        });
        usuarios.createContext("/internal/v1/supervision/me/asignados", intercambio -> {
            try (intercambio) {
                var headers = intercambio.getRequestHeaders();
                if (!intercambio.getRequestMethod().equals("GET")
                        || !INTERNO.equals(headers.getFirst("X-TioTec-Internal-Token"))) {
                    intercambio.sendResponseHeaders(403, -1);
                    return;
                }
                UUID supervisor = SESIONES.get(headers.getFirst("Authorization"));
                var lista = ID.equals(supervisor) ? List.of(Map.of("nombre", "Ana", "id", ANA),
                        Map.of("nombre", "Luis", "id", LUIS)) : List.of();
                byte[] cuerpo = JSON.writeValueAsBytes(Map.of("supervisorId", supervisor, "usuarios", lista));
                intercambio.sendResponseHeaders(estadoAsignados, cuerpo.length);
                intercambio.getResponseBody().write(cuerpo);
            }
        });
        usuarios.start();
        backend = SpringApplication.run(TioTecBackendApplication.class,
                "--server.port=0", "--TIOTEC_INTERNAL_TOKEN=" + INTERNO,
                "--tiotec.usuarios.puerto=" + usuarios.getAddress().getPort(),
                "--spring.datasource.url=jdbc:h2:file:" + directorio.resolve("tiotec"));
        api = URI.create("http://127.0.0.1:" + backend.getEnvironment().getProperty("local.server.port") + "/api/v1/");
    }

    @BeforeEach
    void preparar() {
        estado = 200;
        estadoAsignados = 200;
        rol = "USUARIO";
    }

    @AfterAll
    static void detener() {
        if (backend != null) backend.close();
        if (usuarios != null) usuarios.stop(0);
    }

    private void comprobar(String metodo, String ruta, String token, int esperado) throws Exception {
        enviar(metodo, ruta, token, null, esperado);
    }

    private JsonNode enviar(String metodo, String ruta, String token, Map<String, ?> cuerpo, int esperado)
            throws Exception {
        var peticion = HttpRequest.newBuilder(api.resolve(ruta));
        if (cuerpo != null) peticion.header("Content-Type", "application/json");
        peticion.method(metodo, cuerpo == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(cuerpo)));
        if (token != null) peticion.header("Authorization", "Bearer " + token);
        var respuesta = HTTP.send(peticion.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(esperado, respuesta.statusCode(), metodo + " " + ruta);
        return JSON.readTree(respuesta.body());
    }

    @Test
    void dosCuentasRespondenLaMismaPreguntaSinCompartirEstado() throws Exception {
        String ruta = EVALUACION + "/respuestas/2";
        enviar("PUT", ruta, JWT, Map.of("respuesta", true), 200);
        var vacia = enviar("GET", EVALUACION + "?usuarioId=" + ID, OTRO_JWT, null, 200);
        assertEquals(OTRO_ID.toString(), vacia.required("usuarioId").asText());
        assertEquals(JSON.createArrayNode(), vacia.required("respuestas"));
        enviar("PUT", ruta, OTRO_JWT, Map.of("respuesta", false), 200);
        enviar("PUT", ruta, OTRO_JWT, Map.of("respuesta", false, "usuarioId", ID), 400);
        comprobar("GET", "evaluaciones/" + ID, OTRO_JWT, 403);
        enviar("PUT", "evaluaciones/" + ID + "/respuestas/2", OTRO_JWT, Map.of("respuesta", false), 403);
        var primera = enviar("GET", EVALUACION, JWT, null, 200);
        var segunda = enviar("GET", EVALUACION, OTRO_JWT, null, 200);
        assertEquals(ID.toString(), primera.required("usuarioId").asText());
        assertEquals(JSON.valueToTree(List.of(Map.of("preguntaId", 2, "respuesta", true))), primera.get("respuestas"));
        assertEquals(JSON.valueToTree(List.of(Map.of("preguntaId", 2, "respuesta", false))), segunda.get("respuestas"));
    }

    @Test
    void elChecklistAislaCreacionLecturaActualizacionYBorrado() throws Exception {
        String ruta = ACCIONES + "/1";
        var pendiente = Map.of("id", 1, "completada", false);
        var terminada = Map.of("id", 1, "completada", true);
        enviar("POST", ACCIONES, JWT, pendiente, 201);
        enviar("POST", ACCIONES, JWT, pendiente, 409);
        assertEquals(JSON.createArrayNode(), enviar("GET", ACCIONES + "?perfilId=" + ID, OTRO_JWT, null, 200));
        comprobar("GET", ruta, OTRO_JWT, 404);
        enviar("PUT", ruta, OTRO_JWT, Map.of("completada", true), 404);
        comprobar("DELETE", ruta + "?usuarioId=" + ID, OTRO_JWT, 404);
        enviar("POST", ACCIONES, OTRO_JWT, Map.of("id", 1, "completada", true, "usuarioId", ID), 400);
        enviar("POST", ACCIONES, OTRO_JWT, pendiente, 201);
        enviar("PUT", ruta, OTRO_JWT, Map.of("completada", true, "perfilId", ID), 400);
        enviar("PUT", ruta, OTRO_JWT, Map.of("completada", true), 200);
        assertEquals(JSON.valueToTree(List.of(pendiente)), enviar("GET", ACCIONES, JWT, null, 200));
        assertEquals(JSON.valueToTree(terminada), enviar("GET", ruta, OTRO_JWT, null, 200));
        comprobar("DELETE", ruta, JWT, 204);
        comprobar("GET", ruta, JWT, 404);
        assertEquals(JSON.valueToTree(List.of(terminada)), enviar("GET", ACCIONES, OTRO_JWT, null, 200));
    }

    @Test
    void soloUsuarioAutenticadoAccedeALasRutasPersonales() throws Exception {
        comprobar("GET", EVALUACION, null, 401);
        comprobar("GET", ACCIONES, null, 401);
        enviar("POST", ACCIONES, JWT, Map.of("id", 4, "completada", true), 400);
        for (String restringido : List.of("ADMINISTRADOR", "SUPERVISOR", "ESPECIALISTA")) {
            rol = restringido;
            comprobar("GET", EVALUACION, JWT, 403);
            comprobar("PUT", EVALUACION + "/respuestas/1", JWT, 403);
            comprobar("GET", ACCIONES, JWT, 403);
            comprobar("POST", ACCIONES, JWT, 403);
            comprobar("PUT", ACCIONES + "/1", JWT, 403);
            comprobar("DELETE", ACCIONES + "/1", JWT, 403);
        }
    }

    @Test
    void requiereJwtYConsultaElRolEnCadaPeticion() throws Exception {
        int antes = CONSULTAS.get();
        comprobar("GET", "preguntas", null, 401);
        assertEquals(antes, CONSULTAS.get());
        comprobar("GET", "preguntas", "invalido", 401);
        comprobar("GET", "preguntas", JWT, 200);
        rol = "SUPERVISOR";
        comprobar("GET", "preguntas", JWT, 403);
        estado = 401;
        comprobar("GET", "preguntas", JWT, 401);
        assertEquals(antes + 4, CONSULTAS.get());
    }

    @Test
    void bloqueaRutasHistoricasInclusoConElMismoUuid() throws Exception {
        for (String perfil : List.of(ID.toString(), UUID.randomUUID().toString())) {
            comprobar("GET", "evaluaciones/" + perfil, JWT, 403);
            comprobar("PUT", "evaluaciones/" + perfil + "/respuestas/1", JWT, 403);
        }
        comprobar("GET", "acciones-preventivas", null, 401);
        comprobar("GET", "acciones-preventivas", JWT, 403);
        comprobar("POST", "acciones-preventivas", JWT, 403);
        for (String metodo : List.of("GET", "PUT", "DELETE")) {
            comprobar(metodo, "acciones-preventivas/1", JWT, 403);
        }
        rol = "ADMINISTRADOR";
        comprobar("GET", "acciones-preventivas", JWT, 403);
        comprobar("GET", "evaluaciones/" + ID, JWT, 403);
    }

    @Test
    void credencialInternaRechazadaOFalloRemotoDenieganElAcceso() throws Exception {
        estado = 403;
        comprobar("GET", "preguntas", JWT, 503);
        estado = 500;
        comprobar("GET", "preguntas", JWT, 503);
    }

    @Test
    void soloEntregaLosSieteCamposDeProgresoSinRespuestasNiMarcasIndividuales() throws Exception {
        rol = "SUPERVISOR";
        var jdbc = backend.getBean(org.springframework.jdbc.core.simple.JdbcClient.class);
        for (int i = 1; i <= 4; i++) {
            jdbc.sql("INSERT INTO respuestas_usuario (usuario_id, pregunta_id, respuesta) VALUES (?, ?, ?)")
                    .params(ANA, i, i > 2).update();
        }
        for (int i : List.of(0, 2)) {
            jdbc.sql("INSERT INTO acciones_usuario (usuario_id, id, completada) VALUES (?, ?, TRUE)")
                    .params(ANA, i).update();
        }
        jdbc.sql("INSERT INTO acciones_usuario (usuario_id, id, completada) VALUES (?, 1, TRUE)")
                .param(LUIS).update();
        var esperado = JSON.readTree("""
                [{"nombre":"Ana","nivelRiesgo":"Medio","preguntasRespondidas":4,"preguntasTotal":4,
                  "accionesCompletadas":1,"accionesPendientes":1,"porcentajeAvance":83},
                 {"nombre":"Luis","nivelRiesgo":"Sin evaluar","preguntasRespondidas":0,"preguntasTotal":4,
                  "accionesCompletadas":0,"accionesPendientes":0,"porcentajeAvance":0}]
                """);
        assertEquals(esperado, enviar("GET", PROGRESO, JWT, null, 200));
        assertEquals(esperado.get(0), enviar("GET", DETALLE + ANA + "/progreso", JWT, null, 200));
    }

    @Test
    void cambiarIdentificadoresNoAmpliaLasAsignaciones() throws Exception {
        rol = "SUPERVISOR";
        String falso = "?supervisorId=" + ID;
        assertEquals(JSON.createArrayNode(), enviar("GET", PROGRESO + falso, OTRO_JWT, null, 200));
        comprobar("GET", DETALLE + ANA + "/progreso" + falso, OTRO_JWT, 403);
        comprobar("GET", DETALLE + UUID.randomUUID() + "/progreso?usuarioId=" + ANA, JWT, 403);
        comprobar("PUT", DETALLE + ANA + "/progreso", JWT, 403);
    }

    @Test
    void soloSupervisorPuedeConsultarProgreso() throws Exception {
        comprobar("GET", PROGRESO, null, 401);
        for (String perfil : List.of("USUARIO", "ADMINISTRADOR", "ESPECIALISTA")) {
            rol = perfil;
            comprobar("GET", PROGRESO, JWT, 403);
            comprobar("GET", DETALLE + ANA + "/progreso", JWT, 403);
        }
    }

    @Test
    void sinAsignacionesVerificablesNoEntregaDatosAunqueLaSesionSeaValida() throws Exception {
        rol = "SUPERVISOR";
        comprobar("GET", PROGRESO, JWT, 200);
        estadoAsignados = 503;
        Assertions.assertFalse(enviar("GET", PROGRESO, JWT, null, 503).toString().contains("Ana"));
        comprobar("GET", DETALLE + ANA + "/progreso", JWT, 503);
    }

    @Test
    void soloEspecialistaPuedeModificarElCatalogo() throws Exception {
        for (String recurso : List.of("preguntas", "recomendaciones")) {
            comprobar("POST", recurso, null, 401);
            for (String perfil : List.of("USUARIO", "SUPERVISOR", "ADMINISTRADOR")) {
                rol = perfil;
                enviar("POST", recurso, JWT, Map.of("texto", "Ejemplo", "rol", "ESPECIALISTA"), 403);
                enviar("PUT", recurso + "/1", JWT, Map.of("texto", "Ejemplo"), 403);
                comprobar("DELETE", recurso + "/1", JWT, 403);
            }
        }
    }

    @Test
    void validaTextoRolesAsociacionesYVersionesInexistentes() throws Exception {
        rol = "ESPECIALISTA";
        for (String recurso : List.of("preguntas", "recomendaciones")) {
            for (String texto : List.of("   ", "x".repeat(513))) {
                enviar("PUT", recurso + "/1", JWT, Map.of("texto", texto), 400);
            }
            enviar("PUT", recurso + "/1", JWT, Map.of("texto", "A", "rol", "ADMINISTRADOR"), 400);
            enviar("PUT", recurso + "/9999", JWT, Map.of("texto", "A"), 404);
            comprobar("DELETE", recurso + "/9999", JWT, 404);
        }
        enviar("POST", "preguntas", JWT, Map.of("texto", "A", "rol", "USUARIO"), 400);
        enviar("POST", "recomendaciones", JWT, Map.of("texto", "B", "preguntaId", 9999), 404);
        enviar("POST", "recomendaciones", JWT, Map.of("texto", "B", "preguntaId", 1), 409);
        enviar("POST", "recomendaciones", JWT, Map.of("texto", "B", "preguntaId", -1), 400);
        enviar("PUT", "recomendaciones/0", JWT, Map.of("texto", "B", "preguntaId", 2), 400);
    }

    @Test
    @Order(Integer.MAX_VALUE - 1)
    void versionaElCatalogoSinReinterpretarRespuestasNiMarcas() throws Exception {
        rol = "ESPECIALISTA";
        int p = enviar("POST", "preguntas", JWT, Map.of("texto", "  Original  "), 201).required("id").asInt();
        int r = enviar("POST", "recomendaciones", JWT, Map.of("texto", "Inicial", "preguntaId", p), 201)
                .required("id").asInt();
        assertEquals("Inicial", enviar("GET", "preguntas", JWT, null, 200).get(4)
                .required("recomendacion").required("texto").asText());

        rol = "USUARIO";
        enviar("PUT", EVALUACION + "/respuestas/" + p, JWT, Map.of("respuesta", false), 200);
        enviar("POST", ACCIONES, JWT, Map.of("id", r, "completada", true), 201);

        rol = "ESPECIALISTA";
        int segunda = enviar("PUT", "recomendaciones/" + r, JWT, Map.of("texto", "Nuevo consejo"), 200)
                .required("id").asInt();
        Assertions.assertNotEquals(r, segunda);
        int nueva = enviar("PUT", "preguntas/" + p, JWT, Map.of("texto", "Revisada"), 200).required("id").asInt();
        Assertions.assertNotEquals(p, nueva);
        enviar("POST", "recomendaciones", JWT, Map.of("texto", "B", "preguntaId", p), 404);

        rol = "USUARIO";
        var actual = enviar("GET", "preguntas", JWT, null, 200).get(4);
        assertEquals(nueva, actual.required("id").asInt());
        assertEquals("Revisada", actual.required("texto").asText());
        var consejo = actual.required("recomendacion");
        assertEquals("Nuevo consejo", consejo.required("texto").asText());
        comprobar("GET", ACCIONES + "/" + r, JWT, 404);
        enviar("PUT", EVALUACION + "/respuestas/" + p, JWT, Map.of("respuesta", true), 404);
        var pendientes = enviar("GET", EVALUACION, JWT, null, 200).required("preguntasPendientes");
        assertEquals(nueva, pendientes.get(pendientes.size() - 1).asInt());

        rol = "ESPECIALISTA";
        comprobar("DELETE", "recomendaciones/" + consejo.required("id").asInt(), JWT, 204);
        Assertions.assertTrue(enviar("GET", "preguntas", JWT, null, 200).get(4).required("recomendacion").isNull());
        comprobar("DELETE", "preguntas/" + nueva, JWT, 204);
        rol = "USUARIO";
        assertEquals(4, enviar("GET", "preguntas", JWT, null, 200).size());

        var jdbc = backend.getBean(org.springframework.jdbc.core.simple.JdbcClient.class);
        assertEquals("Original", jdbc.sql("""
                SELECT p.texto FROM respuestas_usuario u JOIN preguntas p ON p.id = u.pregunta_id
                WHERE u.usuario_id = ? AND p.id = ? AND NOT u.respuesta AND NOT p.activa
                """).params(ID, p).query(String.class).single());
        assertEquals("Inicial", jdbc.sql("""
                SELECT c.texto FROM acciones_usuario a JOIN recomendaciones c ON c.id = a.id
                WHERE a.usuario_id = ? AND c.id = ? AND a.completada AND NOT c.activa
                """).params(ID, r).query(String.class).single());
    }

    @Test
    @Order(Integer.MAX_VALUE)
    void usuariosDesconectadoNoPermiteReutilizarUnaValidacionAnterior() throws Exception {
        comprobar("GET", "preguntas", JWT, 200);
        usuarios.stop(0);
        usuarios = null;
        rol = "SUPERVISOR";
        comprobar("GET", PROGRESO, JWT, 503);
        comprobar("GET", "preguntas", JWT, 503);
        comprobar("GET", "preguntas", null, 401);
    }
}
