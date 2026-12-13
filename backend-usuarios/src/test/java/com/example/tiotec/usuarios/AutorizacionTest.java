package com.example.tiotec.usuarios;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;

class AutorizacionTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient CLIENTE = HttpClient.newHttpClient();
    private static final String CLAVE = UUID.randomUUID().toString();
    private static final String ME = "usuarios/me";
    private static final String ASIGNADOS = "supervision/me/usuarios";
    @TempDir
    static Path directorio;
    private static ServletWebServerApplicationContext contexto;
    private static URI api;
    private static String adminId;
    private static String admin;
    private static String usuario;
    private static String usuarioId;

    private static void iniciar(String inicial) {
        contexto = (ServletWebServerApplicationContext) SpringApplication.run(UsuariosApplication.class,
                "--server.port=0", ClaveJwtPrueba.argumento(), ClaveJwtPrueba.argumentoInterno(),
                "--TIOTEC_ADMIN_INICIAL_ID=" + inicial,
                "--spring.datasource.url=jdbc:h2:file:" + directorio.resolve("usuarios"));
        api = URI.create("http://127.0.0.1:" + contexto.getWebServer().getPort() + "/api/v1/");
    }

    @BeforeAll
    static void preparar() throws Exception {
        iniciar("");
        adminId = registrar("ana@example.org");
        usuarioId = registrar("luis@example.org");
        usuario = login("luis@example.org");
        contexto.close();
        iniciar(adminId);
        admin = login("ana@example.org");
        contexto.close();
        // Con un administrador existente, otro UUID de arranque no debe elevarse.
        iniciar(usuarioId);
    }

    @AfterAll
    static void detener() {
        if (contexto != null) contexto.close();
    }

    private static String registrar(String correo) throws Exception {
        var creado = enviar("POST", "auth/registro", null, Map.of("correo", correo, "nombre", "Alex",
                "apellido", "Díaz", "contrasena", CLAVE), 201);
        assertEquals("USUARIO", creado.required("rol").asText());
        return creado.required("id").asText();
    }

    private static String login(String correo) throws Exception {
        return enviar("POST", "auth/login", null, Map.of("correo", correo, "contrasena", CLAVE), 200)
                .required("token").asText();
    }

    private static JsonNode enviar(String metodo, String ruta, String token, Map<String, ?> cuerpo,
                                   int esperado) throws Exception {
        var peticion = HttpRequest.newBuilder(api.resolve(ruta));
        if (token != null) peticion.header("Authorization", "Bearer " + token);
        if (cuerpo != null) peticion.header("Content-Type", "application/json");
        peticion.method(metodo, cuerpo == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(cuerpo)));
        var respuesta = CLIENTE.send(peticion.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(esperado, respuesta.statusCode(), metodo + " " + ruta);
        return JSON.readTree(respuesta.body());
    }

    @Test
    void validacionInternaExigeAmbasCredencialesYDevuelveSoloIdentidadVigente() throws Exception {
        var cuenta = cuenta("USUARIO");
        validarInternamente(null, ClaveJwtPrueba.INTERNO, 401);
        validarInternamente(cuenta.token(), null, 403);
        validarInternamente(cuenta.token(), UUID.randomUUID().toString(), 403);
        var sesion = validarInternamente(cuenta.token(), ClaveJwtPrueba.INTERNO, 200);
        assertEquals(JSON.valueToTree(Map.of("id", cuenta.id(), "rol", "USUARIO", "activo", true)), sesion);
        String ruta = "usuarios/" + cuenta.id() + "/rol";
        enviar("PUT", ruta, admin, Map.of("rol", "SUPERVISOR"), 200);
        assertEquals("SUPERVISOR", validarInternamente(cuenta.token(), ClaveJwtPrueba.INTERNO, 200)
                .required("rol").asText());
        enviar("PUT", ruta, admin, Map.of("rol", "USUARIO"), 200);
        validarInternamente(cuenta.token(), ClaveJwtPrueba.INTERNO, 401);
        String nuevo = login(cuenta.correo());
        cambiarEstado(cuenta.id(), false);
        validarInternamente(nuevo, ClaveJwtPrueba.INTERNO, 401);
    }

    private JsonNode validarInternamente(String jwt, String interno, int estado) throws Exception {
        var solicitud = HttpRequest.newBuilder(api.resolve("/internal/v1/sesiones/validar"))
                .POST(HttpRequest.BodyPublishers.noBody());
        return enviarInterna(solicitud, jwt, interno, estado);
    }

    private JsonNode enviarInterna(HttpRequest.Builder solicitud, String jwt, String interno, int estado) throws Exception {
        if (jwt != null) solicitud.header("Authorization", "Bearer " + jwt);
        if (interno != null) solicitud.header("X-TioTec-Internal-Token", interno);
        var respuesta = CLIENTE.send(solicitud.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(estado, respuesta.statusCode());
        return JSON.readTree(respuesta.body());
    }

    @Test
    void sinTokenDevuelve401() throws Exception {
        enviar("GET", ME, null, null, 401);
        enviar("GET", "usuarios", null, null, 401);
        enviar("PUT", ME, null, Map.of(), 401);
        enviar("PUT", "usuarios/" + usuarioId + "/rol", null, Map.of("rol", "SUPERVISOR"), 401);
    }

    @Test
    void rechazaFirmaAlteradaYTokenVencido() throws Exception {
        int firma = usuario.lastIndexOf('.') + 1;
        String alterado = usuario.substring(0, firma) + (usuario.charAt(firma) == 'A' ? "B" : "A")
                + usuario.substring(firma + 1);
        enviar("GET", ME, alterado, null, 401);
        validarInternamente(alterado, ClaveJwtPrueba.INTERNO, 401);

        var vencido = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
                .issuer("backend-usuarios").subject(usuarioId).claim("rol", "USUARIO")
                .expirationTime(Date.from(Instant.now().minusSeconds(2))).build());
        vencido.sign(new MACSigner(ClaveJwtPrueba.clave()));
        enviar("GET", ME, vencido.serialize(), null, 401);
        validarInternamente(vencido.serialize(), ClaveJwtPrueba.INTERNO, 401);
    }

    @Test
    void consultaYEditaSoloSuPerfilTrasReiniciar() throws Exception {
        var anterior = enviar("GET", ME, admin, null, 200);
        var propio = enviar("GET", ME, usuario, null, 200);
        assertEquals(usuarioId, propio.required("id").asText());
        assertEquals("USUARIO", propio.required("rol").asText());
        var cambios = Map.of("nombre", " Luis ", "apellido", "Pérez", "correo", " LUIS2@EXAMPLE.ORG ");
        var editado = enviar("PUT", ME, usuario, cambios, 200);
        assertEquals("Luis", editado.required("nombre").asText());
        assertEquals("luis2@example.org", editado.required("correo").asText());
        assertEquals(usuarioId, editado.required("id").asText());
        assertEquals(editado, enviar("GET", ME, usuario, null, 200));
        enviar("PUT", ME, usuario, Map.of("id", adminId, "nombre", "Otro"), 400);
        enviar("PUT", ME, usuario, Map.of("rol", "ADMINISTRADOR"), 400);
        enviar("PUT", ME, usuario, Map.of("nombre", "Luis", "apellido", "Díaz", "correo", "ana@example.org"), 409);
        assertEquals(anterior, enviar("GET", ME, admin, null, 200));
        assertEquals(editado, enviar("GET", ME, usuario, null, 200));
    }

    @Test
    void usuarioNoPuedeListarNiCambiarRoles() throws Exception {
        enviar("GET", "usuarios", usuario, null, 403);
        enviar("PUT", "usuarios/" + adminId + "/rol", usuario, Map.of("rol", "USUARIO"), 403);
        enviar("PUT", "usuarios/" + usuarioId + "/rol", usuario, Map.of("rol", "ADMINISTRADOR"), 403);
    }

    @Test
    void administradorListaSinCredencialesYNoPuedeCambiarSuRol() throws Exception {
        var lista = enviar("GET", "usuarios", admin, null, 200);
        assertTrue(lista.size() >= 2);
        for (var perfil : lista) {
            assertEquals(5, perfil.size());
            assertTrue(perfil.has("id") && perfil.has("nombre") && perfil.has("apellido")
                    && perfil.has("correo") && perfil.has("rol"));
        }
        enviar("PUT", "usuarios/" + adminId + "/rol", admin, Map.of("rol", "USUARIO"), 403);
        assertEquals("ADMINISTRADOR", enviar("GET", ME, admin, null, 200).required("rol").asText());
    }

    @Test
    void cambiosDeRolSeAplicanDeInmediatoYSalirDeSupervisorRevocaElToken() throws Exception {
        String id = registrar("equipo@example.org");
        String token = login("equipo@example.org");
        String ruta = "usuarios/" + id + "/rol";
        enviar("PUT", ruta, admin, Map.of("rol", "DESCONOCIDO"), 400);
        enviar("PUT", "usuarios/" + UUID.randomUUID() + "/rol", admin, Map.of("rol", "USUARIO"), 404);
        for (String rol : new String[]{"ADMINISTRADOR", "SUPERVISOR", "ESPECIALISTA", "USUARIO"}) {
            enviar("PUT", ruta, admin, Map.of("rol", rol), 200);
            if (rol.equals("ESPECIALISTA")) {
                enviar("GET", ME, token, null, 401);
                token = login("equipo@example.org");
            }
            assertEquals(rol, enviar("GET", ME, token, null, 200).required("rol").asText());
            enviar("GET", "usuarios", token, null, rol.equals("ADMINISTRADOR") ? 200 : 403);
        }
    }

    private record Cuenta(String id, String correo, String token) {}

    private Cuenta cuenta(String rol) throws Exception {
        String correo = UUID.randomUUID() + "@example.org";
        String id = registrar(correo);
        if (!rol.equals("USUARIO")) {
            enviar("PUT", "usuarios/" + id + "/rol", admin, Map.of("rol", rol), 200);
        }
        return new Cuenta(id, correo, login(correo));
    }

    private JsonNode asignar(String supervisor, String destino, int estado) throws Exception {
        return enviar("POST", "asignaciones", admin,
                Map.of("supervisorId", supervisor, "usuarioId", destino), estado);
    }

    private void cambiarEstado(String id, boolean activo) throws Exception {
        var respuesta = enviar("PUT", "usuarios/" + id + "/estado", admin, Map.of("activo", activo), 200);
        assertEquals(activo, respuesta.required("activo").asBoolean());
        var cuenta = enviar("GET", "usuarios/" + id, admin, null, 200);
        assertEquals(respuesta, cuenta);
    }

    private void comprobarRetirada(String id) throws Exception {
        var historial = enviar("GET", "asignaciones", admin, null, 200);
        for (var fila : historial) {
            if (id.equals(fila.required("id").asText())) {
                assertFalse(fila.required("activa").asBoolean());
                assertTrue(fila.required("fechaRevocacion").isTextual());
                return;
            }
        }
        fail("Falta la asignación retirada en el historial.");
    }

    @Test
    void consultaInternaExigeCredencialSupervisorYAsignacionVigente() throws Exception {
        var uno = cuenta("SUPERVISOR");
        var dos = cuenta("SUPERVISOR");
        var id = asignar(uno.id(), usuarioId, 201).required("id").asText();
        asignar(dos.id(), registrar("otra@example.org"), 201);
        var ruta = api.resolve("/internal/v1/supervision/me/asignados?supervisorId=" + dos.id());
        String interno = ClaveJwtPrueba.INTERNO;
        enviarInterna(HttpRequest.newBuilder(ruta), uno.token(), null, 403);
        enviarInterna(HttpRequest.newBuilder(ruta), uno.token(), UUID.randomUUID().toString(), 403);
        enviarInterna(HttpRequest.newBuilder(ruta), usuario, interno, 403);
        var datos = enviarInterna(HttpRequest.newBuilder(ruta), uno.token(), interno, 200);
        assertEquals(uno.id(), datos.required("supervisorId").asText());
        assertEquals(1, datos.required("usuarios").size());
        assertEquals(usuarioId, datos.get("usuarios").get(0).required("id").asText());
        assertEquals(2, datos.get("usuarios").get(0).size());
        enviar("DELETE", "asignaciones/" + id, admin, null, 204);
        assertTrue(enviarInterna(HttpRequest.newBuilder(ruta), uno.token(), interno, 200)
                .required("usuarios").isEmpty());
    }

    @Test
    void supervisorSoloVeDatosBasicosPropiosAunqueEnvieOtroId() throws Exception {
        var uno = cuenta("SUPERVISOR");
        var dos = cuenta("SUPERVISOR");
        String propio = registrar("propio@example.org");
        String ajeno = registrar("ajeno@example.org");
        var creada = enviar("POST", "asignaciones", admin, Map.of("supervisorId", uno.id(),
                "usuarioId", propio, "asignadoPor", dos.id()), 201);
        assertEquals(adminId, creada.required("asignadoPor").asText());
        assertTrue(creada.required("activa").asBoolean());
        assertTrue(creada.required("fechaAsignacion").isTextual());
        asignar(dos.id(), ajeno, 201);
        var visibles = enviar("GET", ASIGNADOS, uno.token(), null, 200);
        assertEquals(JSON.valueToTree(List.of(Map.of("id", propio, "nombre", "Alex", "apellido", "Díaz"))), visibles);
        assertEquals(visibles, enviar("GET", ASIGNADOS + "?supervisorId=" + dos.id(), uno.token(), null, 200));
        assertEquals(ajeno, enviar("GET", ASIGNADOS, dos.token(), null, 200).get(0).required("id").asText());
        enviar("GET", "usuarios/" + ajeno, uno.token(), null, 403);
        enviar("GET", "supervision/" + dos.id() + "/usuarios", uno.token(), null, 403);
    }

    @Test
    void soloAdministradorGestionaAsignacionesYEstado() throws Exception {
        var supervisor = cuenta("SUPERVISOR");
        var especialista = cuenta("ESPECIALISTA");
        String id = asignar(supervisor.id(), usuarioId, 201).required("id").asText();
        for (String token : List.of(usuario, supervisor.token(), especialista.token())) {
            enviar("GET", "asignaciones", token, null, 403);
            enviar("POST", "asignaciones", token, Map.of("supervisorId", supervisor.id(), "usuarioId", usuarioId), 403);
            enviar("DELETE", "asignaciones/" + id, token, null, 403);
            enviar("PUT", "usuarios/" + usuarioId + "/estado", token, Map.of("activo", false), 403);
        }
        for (String token : List.of(admin, usuario, especialista.token())) {
            enviar("GET", ASIGNADOS, token, null, 403);
        }
        enviar("GET", ASIGNADOS, null, null, 401);
        enviar("GET", "asignaciones", null, null, 401);
        enviar("PUT", "usuarios/" + adminId + "/estado", admin, Map.of("activo", false), 403);
        enviar("PUT", "usuarios/" + usuarioId + "/estado", admin, Map.of("activo", "false"), 400);
        assertEquals(1, enviar("GET", ASIGNADOS, supervisor.token(), null, 200).size());
    }

    @Test
    void validaCuentasRolesDuplicadosYReasignacionConHistorial() throws Exception {
        var supervisor = cuenta("SUPERVISOR");
        asignar(UUID.randomUUID().toString(), usuarioId, 404);
        asignar(supervisor.id(), UUID.randomUUID().toString(), 404);
        asignar(usuarioId, adminId, 400);
        asignar(supervisor.id(), adminId, 400);
        asignar(supervisor.id(), supervisor.id(), 400);
        for (int ciclo = 0; ciclo < 2; ciclo++) {
            String id = asignar(supervisor.id(), usuarioId, 201).required("id").asText();
            asignar(supervisor.id(), usuarioId, 409);
            enviar("DELETE", "asignaciones/" + id, admin, null, 204);
            enviar("DELETE", "asignaciones/" + id, admin, null, 204);
            comprobarRetirada(id);
            assertTrue(enviar("GET", ASIGNADOS, supervisor.token(), null, 200).isEmpty());
        }
    }

    @Test
    void desactivarUsuarioRevocaSesionesYReactivarNoRestauraAsignaciones() throws Exception {
        var supervisor = cuenta("SUPERVISOR");
        var destino = cuenta("USUARIO");
        String segundoToken = login(destino.correo());
        String id = asignar(supervisor.id(), destino.id(), 201).required("id").asText();
        cambiarEstado(destino.id(), false);
        enviar("GET", ME, destino.token(), null, 401);
        enviar("POST", "auth/login", null, Map.of("correo", destino.correo(), "contrasena", CLAVE), 401);
        asignar(supervisor.id(), destino.id(), 409);
        comprobarRetirada(id);
        cambiarEstado(destino.id(), true);
        enviar("GET", ME, segundoToken, null, 401);
        enviar("GET", ME, login(destino.correo()), null, 200);
        assertTrue(enviar("GET", ASIGNADOS, supervisor.token(), null, 200).isEmpty());
    }

    @Test
    void desactivarSupervisorRevocaTodosSusVinculosYSuSesion() throws Exception {
        var supervisor = cuenta("SUPERVISOR");
        String primero = asignar(supervisor.id(), usuarioId, 201).required("id").asText();
        String segundo = asignar(supervisor.id(), registrar("segunda@example.org"), 201).required("id").asText();
        cambiarEstado(supervisor.id(), false);
        asignar(supervisor.id(), usuarioId, 409);
        comprobarRetirada(primero);
        comprobarRetirada(segundo);
        cambiarEstado(supervisor.id(), true);
        enviar("GET", ASIGNADOS, supervisor.token(), null, 401);
        assertTrue(enviar("GET", ASIGNADOS, login(supervisor.correo()), null, 200).isEmpty());
    }

    @Test
    void cambiarRolDelSupervisorRevocaAsignacionesInclusoSiRecuperaElRol() throws Exception {
        var supervisor = cuenta("SUPERVISOR");
        String id = asignar(supervisor.id(), usuarioId, 201).required("id").asText();
        String ruta = "usuarios/" + supervisor.id() + "/rol";
        enviar("PUT", ruta, admin, Map.of("rol", "SUPERVISOR"), 200);
        assertEquals(1, enviar("GET", ASIGNADOS, supervisor.token(), null, 200).size());
        enviar("PUT", ruta, admin, Map.of("rol", "ESPECIALISTA"), 200);
        enviar("GET", ME, supervisor.token(), null, 401);
        comprobarRetirada(id);
        enviar("GET", ASIGNADOS, login(supervisor.correo()), null, 403);
        enviar("PUT", ruta, admin, Map.of("rol", "SUPERVISOR"), 200);
        assertTrue(enviar("GET", ASIGNADOS, login(supervisor.correo()), null, 200).isEmpty());
    }
}
