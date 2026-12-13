package com.example.tiotec.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EvaluacionControllerTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static ServletWebServerApplicationContext backend;
    private static MockMvc mvc;

    @TempDir
    static Path directorio;

    private static final UUID LEGADO = UUID.randomUUID();

    @BeforeAll
    static void prepararBaseAnterior() throws Exception {
        try (var conexion = DriverManager.getConnection("jdbc:h2:file:" + directorio.resolve("tiotec"), "pruebas", "");
             var sql = conexion.createStatement()) {
            sql.execute("CREATE TABLE preguntas (id INT PRIMARY KEY, texto VARCHAR(512) NOT NULL, orden INT NOT NULL UNIQUE)");
            sql.execute("INSERT INTO preguntas VALUES (1, 'Pregunta previa', 1)");
            sql.execute("""
                    CREATE TABLE respuestas_evaluacion (
                        perfil_id UUID NOT NULL, pregunta_id INT NOT NULL REFERENCES preguntas(id),
                        respuesta BOOLEAN NOT NULL, PRIMARY KEY (perfil_id, pregunta_id))
                    """);
            sql.execute("CREATE TABLE acciones_usuario (usuario_id UUID, id INT CHECK (id BETWEEN 0 AND 3), completada BOOLEAN NOT NULL, PRIMARY KEY(usuario_id,id))");
            sql.execute("CREATE TABLE acciones_preventivas (id INT PRIMARY KEY, completada BOOLEAN NOT NULL)");
            sql.execute("INSERT INTO acciones_preventivas VALUES (0, TRUE)");
            try (var insertar = conexion.prepareStatement("INSERT INTO respuestas_evaluacion VALUES (?, 1, TRUE)")) {
                insertar.setObject(1, LEGADO);
                insertar.executeUpdate();
            }
        }
        iniciar();
        var jdbc = backend.getBean(JdbcClient.class);
        jdbc.sql("INSERT INTO recomendaciones (id, pregunta_id, texto, activa) VALUES (9000, 1, 'Histórica', FALSE)").update();
        jdbc.sql("INSERT INTO acciones_usuario VALUES (?, 9000, TRUE)").param(UUID.randomUUID()).update();
    }

    static void iniciar() {
        backend = (ServletWebServerApplicationContext) SpringApplication.run(TioTecBackendApplication.class,
                "--TIOTEC_INTERNAL_TOKEN=" + UUID.randomUUID(), "--spring.datasource.username=pruebas",
                "--spring.datasource.password=",
                "--server.port=0", "--spring.datasource.url=jdbc:h2:file:" + directorio.resolve("tiotec"));
        // Prueba aislada de MVC y persistencia. SeguridadTest comprueba la autorización HTTP real.
        mvc = MockMvcBuilders.webAppContextSetup(backend).build();
    }

    @AfterAll
    static void detener() {
        if (backend != null) {
            backend.close();
        }
    }

    @Test
    void listaLasCuatroPreguntasEnElOrdenDeLaApp() throws Exception {
        var preguntas = get("/preguntas", 200);
        assertEquals(4, preguntas.size());
        assertEquals("Pregunta previa", preguntas.get(0).required("texto").asText());
        for (int i = 0; i < 4; i++) {
            var pregunta = preguntas.get(i);
            assertEquals(i + 1, pregunta.required("id").asInt());
            assertEquals(i + 1, pregunta.required("orden").asInt());
            assertEquals(i, pregunta.required("recomendacion").required("id").asInt());
        }
    }

    @Test
    void guardaActualizaYRepiteLaMismaRespuestaSinDuplicarla() throws Exception {
        UUID perfil = UUID.randomUUID();
        String pregunta = "/evaluaciones/me/respuestas/2";

        assertEquals(JSON.readTree("""
                {"preguntaId":2,"respuesta":true}
                """), put(perfil, pregunta, "{\"respuesta\":true}", 200));
        comprobarEvaluacion(perfil, "[{\"preguntaId\":2,\"respuesta\":true}]", "[1,3,4]");

        JsonNode actualizada = JSON.readTree("{\"preguntaId\":2,\"respuesta\":false}");
        assertEquals(actualizada, put(perfil, pregunta, "{\"respuesta\":false}", 200));
        assertEquals(actualizada, put(perfil, pregunta, "{\"respuesta\":false}", 200));
        comprobarEvaluacion(perfil, "[{\"preguntaId\":2,\"respuesta\":false}]", "[1,3,4]");
        comprobarEvaluacion(UUID.randomUUID(), "[]", "[1,2,3,4]");
    }

    @Test
    void detectaPendientesDesdeUnaEvaluacionVaciaHastaUnaCompleta() throws Exception {
        UUID perfil = UUID.randomUUID();
        comprobarEvaluacion(perfil, "[]", "[1,2,3,4]");

        for (int id : new int[] {4, 2, 3, 1}) {
            put(perfil, "/evaluaciones/me/respuestas/" + id, "{\"respuesta\":false}", 200);
        }
        comprobarEvaluacion(perfil, """
                [
                  {"preguntaId":1,"respuesta":false},
                  {"preguntaId":2,"respuesta":false},
                  {"preguntaId":3,"respuesta":false},
                  {"preguntaId":4,"respuesta":false}
                ]
                """, "[]");
    }

    @Test
    void rechazaPreguntasInexistentesYRespuestasInvalidas() throws Exception {
        UUID perfil = UUID.randomUUID();
        String respuestas = "/evaluaciones/me/respuestas/";
        put(perfil, respuestas + "99", "{\"respuesta\":true}", 404);
        put(perfil, respuestas + "1", "{}", 400);
        put(perfil, respuestas + "1", "{\"respuesta\":null}", 400);
        put(perfil, respuestas + "1", "{\"respuesta\":\"false\"}", 400);
        put(perfil, respuestas + "1", "{\"respuesta\":1}", 400);
        comprobarEvaluacion(perfil, "[]", "[1,2,3,4]");
    }

    @Test
    void conservaLaRespuestaAlReiniciarElBackend() throws Exception {
        UUID perfil = UUID.randomUUID();
        put(perfil, "/evaluaciones/me/respuestas/3", "{\"respuesta\":true}", 200);

        detener();
        iniciar();

        comprobarEvaluacion(perfil, "[{\"preguntaId\":3,\"respuesta\":true}]", "[1,2,4]");
    }

    @Test
    void conservaElLegadoSinAtribuirloAunqueCoincidaElUuid() throws Exception {
        comprobarEvaluacion(LEGADO, "[]", "[1,2,3,4]");
        var ruta = "/api/v1/acciones-preventivas/me";
        assertEquals(JSON.createArrayNode(), enviar(MockMvcRequestBuilders.get(ruta).principal(LEGADO::toString), 200));
        put(LEGADO, "/evaluaciones/me/respuestas/1", "{\"respuesta\":false}", 200);
        enviar(MockMvcRequestBuilders.post(ruta).principal(LEGADO::toString).contentType("application/json")
                .content("{\"id\":0,\"completada\":false}"), 201);
        detener();
        iniciar();
        comprobarEvaluacion(LEGADO, "[{\"preguntaId\":1,\"respuesta\":false}]", "[2,3,4]");
        assertEquals(JSON.readTree("[{\"id\":0,\"completada\":false}]"),
                enviar(MockMvcRequestBuilders.get(ruta).principal(LEGADO::toString), 200));
        var jdbc = backend.getBean(JdbcClient.class);
        assertEquals(true, jdbc.sql("SELECT respuesta FROM respuestas_evaluacion WHERE perfil_id = ? AND pregunta_id = 1")
                .param(LEGADO).query(Boolean.class).single());
        assertEquals(true, jdbc.sql("SELECT completada FROM acciones_preventivas WHERE id = 0")
                .query(Boolean.class).single());
    }

    private static void comprobarEvaluacion(UUID perfil, String respuestas, String pendientes) throws Exception {
        assertEquals(JSON.readTree("""
                {"usuarioId":"%s","respuestas":%s,"preguntasPendientes":%s}
                """.formatted(perfil, respuestas, pendientes)), enviar(MockMvcRequestBuilders.get("/api/v1/evaluaciones/me")
                        .principal(perfil::toString), 200));
    }

    private static JsonNode get(String ruta, int estado) throws Exception {
        return enviar(MockMvcRequestBuilders.get("/api/v1" + ruta), estado);
    }

    private static JsonNode put(UUID perfil, String ruta, String cuerpo, int estado) throws Exception {
        return enviar(MockMvcRequestBuilders.put("/api/v1" + ruta).principal(perfil::toString)
                .contentType("application/json").content(cuerpo), estado);
    }

    private static JsonNode enviar(MockHttpServletRequestBuilder peticion, int estado) throws Exception {
        var respuesta = mvc.perform(peticion).andReturn().getResponse();
        assertEquals(estado, respuesta.getStatus());
        return JSON.readTree(respuesta.getContentAsString(StandardCharsets.UTF_8));
    }
}
