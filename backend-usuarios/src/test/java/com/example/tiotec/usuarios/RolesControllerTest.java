package com.example.tiotec.usuarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;

class RolesControllerTest {
    @TempDir
    Path directorio;

    @Test
    void devuelveLosCuatroRolesConDescripcion() throws Exception {
        var roles = consultarEnServicioIndependiente();
        assertEquals(List.of("USUARIO", "SUPERVISOR", "ESPECIALISTA", "ADMINISTRADOR"),
                roles.stream().map(RolesController.Rol::nombre).toList());
        assertEquals(List.of(1, 2, 3, 4), roles.stream().map(RolesController.Rol::id).toList());
        assertTrue(roles.stream().allMatch(rol -> !rol.descripcion().isBlank()));
        assertTrue(roles.get(0).descripcion().contains("evaluación"));
    }

    @Test
    void reiniciaConSuPropioArchivoH2SinDuplicarRoles() throws Exception {
        var iniciales = consultarEnServicioIndependiente();
        assertTrue(Files.isRegularFile(directorio.resolve("usuarios.mv.db")));
        assertEquals(4, iniciales.size());
        assertEquals(iniciales, consultarEnServicioIndependiente());
    }

    private List<RolesController.Rol> consultarEnServicioIndependiente() throws Exception {
        try (var contexto = SpringApplication.run(UsuariosApplication.class,
                "--server.port=0",
                ClaveJwtPrueba.argumento(), ClaveJwtPrueba.argumentoInterno(),
                "--TIOTEC_ADMIN_INICIAL_ID=",
                "--spring.datasource.url=jdbc:h2:file:" + directorio.resolve("usuarios"))) {
            int puerto = ((ServletWebServerApplicationContext) contexto).getWebServer().getPort();
            URI uri = URI.create("http://127.0.0.1:" + puerto + "/api/v1/roles");
            var solicitud = HttpRequest.newBuilder(uri).GET().build();
            var respuesta = HttpClient.newHttpClient().send(solicitud, HttpResponse.BodyHandlers.ofString());
            assertEquals(200, respuesta.statusCode(), respuesta::body);
            var json = contexto.getBean(ObjectMapper.class);
            return List.of(json.readValue(respuesta.body(), RolesController.Rol[].class));
        }
    }
}
