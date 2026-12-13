package com.example.tiotec.backend;

import com.fasterxml.jackson.databind.JsonNode;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class EvaluacionController {
    private final JdbcClient jdbc;

    public EvaluacionController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/preguntas")
    public List<Pregunta> listarPreguntas() {
        return jdbc.sql("""
                SELECT p.id, p.texto, COALESCE(p.posicion, p.orden) AS posicion, r.id AS rid, r.texto AS consejo
                FROM preguntas p LEFT JOIN recomendaciones r ON r.pregunta_activa = p.id
                WHERE p.activa ORDER BY posicion
                """)
                .query((rs, fila) -> new Pregunta(rs.getInt("id"), rs.getString("texto"), rs.getInt("posicion"),
                        rs.getObject("rid") == null ? null : new Recomendacion(rs.getInt("rid"), rs.getString("consejo"))))
                .list();
    }

    @PutMapping("/evaluaciones/me/respuestas/{preguntaId}")
    public Respuesta guardarRespuesta(
            Principal principal,
            @PathVariable int preguntaId,
            @RequestBody JsonNode cuerpo) {
        JsonNode valor = cuerpo.path("respuesta");
        if (cuerpo.size() != 1 || !valor.isBoolean()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La respuesta debe ser true o false.");
        }

        boolean respuesta = valor.booleanValue();
        int filas = jdbc.sql("""
                MERGE INTO respuestas_usuario (usuario_id, pregunta_id, respuesta)
                KEY (usuario_id, pregunta_id)
                SELECT ?, id, ? FROM preguntas WHERE id = ? AND activa
                """)
                .params(UUID.fromString(principal.getName()), respuesta, preguntaId)
                .update();
        if (filas == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "La pregunta no existe.");
        }
        return new Respuesta(preguntaId, respuesta);
    }

    @GetMapping("/evaluaciones/me")
    public Evaluacion consultarEvaluacion(Principal principal) {
        UUID usuarioId = UUID.fromString(principal.getName());
        List<Respuesta> respuestas = new ArrayList<>();
        List<Integer> pendientes = new ArrayList<>();

        jdbc.sql("""
                SELECT p.id, r.respuesta
                FROM preguntas p
                LEFT JOIN respuestas_usuario r ON r.pregunta_id = p.id AND r.usuario_id = ?
                WHERE p.activa ORDER BY COALESCE(p.posicion, p.orden)
                """)
                .param(usuarioId)
                .query((rs, fila) -> new EstadoPregunta(rs.getInt("id"), rs.getObject("respuesta", Boolean.class)))
                .list()
                .forEach(estado -> {
                    if (estado.respuesta() == null) {
                        pendientes.add(estado.preguntaId());
                    } else {
                        respuestas.add(new Respuesta(estado.preguntaId(), estado.respuesta()));
                    }
                });
        return new Evaluacion(usuarioId, respuestas, pendientes);
    }

    public record Pregunta(int id, String texto, int orden, Recomendacion recomendacion) {}
    public record Recomendacion(int id, String texto) {}

    public record Respuesta(int preguntaId, boolean respuesta) {}

    public record Evaluacion(UUID usuarioId, List<Respuesta> respuestas, List<Integer> preguntasPendientes) {}

    private record EstadoPregunta(int preguntaId, Boolean respuesta) {}
}
