package com.example.tiotec.backend;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
@Transactional
public class CatalogoController {
    private final JdbcClient jdbc;

    public CatalogoController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Pregunta(int id, String texto, int orden) {}
    public record Recomendacion(int id, int preguntaId, String texto) {}

    @PostMapping("/preguntas")
    @ResponseStatus(HttpStatus.CREATED)
    public Pregunta crearPregunta(@RequestBody JsonNode cuerpo) {
        return insertarPregunta(texto(cuerpo, 1), null);
    }

    @PutMapping("/preguntas/{id}")
    public Pregunta editarPregunta(@PathVariable int id, @RequestBody JsonNode cuerpo) {
        String texto = texto(cuerpo, 1);
        var anterior = bloquearPregunta(id);
        if (texto.equals(anterior.texto())) return anterior;
        var consejo = jdbc.sql("SELECT id, pregunta_id, texto FROM recomendaciones WHERE pregunta_activa = ?")
                .param(id).query(Recomendacion.class).optional();
        retirar(id);
        var nueva = insertarPregunta(texto, anterior);
        consejo.ifPresent(c -> insertarRecomendacion(nueva.id(), c.texto(), c.id()));
        return nueva;
    }

    @DeleteMapping("/preguntas/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void desactivarPregunta(@PathVariable int id) {
        bloquearPregunta(id);
        retirar(id);
    }

    private void retirar(int id) {
        jdbc.sql("UPDATE recomendaciones SET activa = FALSE WHERE pregunta_activa = ?").param(id).update();
        jdbc.sql("UPDATE preguntas SET activa = FALSE WHERE id = ?").param(id).update();
    }

    private Pregunta bloquearPregunta(int id) {
        return jdbc.sql("SELECT id, texto, COALESCE(posicion, orden) AS orden FROM preguntas WHERE id = ? AND activa FOR UPDATE")
                .param(id).query(Pregunta.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pregunta inexistente o inactiva."));
    }

    private Pregunta insertarPregunta(String texto, Pregunta anterior) {
        int id = jdbc.sql("SELECT NEXT VALUE FOR nueva_pregunta").query(Integer.class).single();
        int orden = anterior == null ? id : anterior.orden();
        jdbc.sql("INSERT INTO preguntas (id, texto, orden, posicion, anterior) VALUES (?, ?, ?, ?, ?)")
                .params(id, texto, id, orden, anterior == null ? null : anterior.id()).update();
        return new Pregunta(id, texto, orden);
    }

    @PostMapping("/recomendaciones")
    @ResponseStatus(HttpStatus.CREATED)
    public Recomendacion crearRecomendacion(@RequestBody JsonNode cuerpo) {
        String texto = texto(cuerpo, 2);
        var pregunta = cuerpo.path("preguntaId");
        if (!pregunta.isIntegralNumber() || !pregunta.canConvertToInt() || pregunta.intValue() < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Se requiere un preguntaId entero positivo.");
        }
        int id = pregunta.intValue();
        bloquearPregunta(id);
        if (jdbc.sql("SELECT id FROM recomendaciones WHERE pregunta_activa = ?").param(id)
                .query(Integer.class).optional().isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La pregunta ya tiene una recomendación activa.");
        }
        return insertarRecomendacion(id, texto, null);
    }

    @PutMapping("/recomendaciones/{id}")
    public Recomendacion editarRecomendacion(@PathVariable int id, @RequestBody JsonNode cuerpo) {
        String texto = texto(cuerpo, 1);
        var anterior = bloquearRecomendacion(id);
        if (texto.equals(anterior.texto())) return anterior;
        retirarRecomendacion(id);
        return insertarRecomendacion(anterior.preguntaId(), texto, id);
    }

    @DeleteMapping("/recomendaciones/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void desactivarRecomendacion(@PathVariable int id) {
        bloquearRecomendacion(id);
        retirarRecomendacion(id);
    }

    private Recomendacion bloquearRecomendacion(int id) {
        var anterior = jdbc.sql("SELECT id, pregunta_id, texto FROM recomendaciones WHERE id = ? AND activa")
                .param(id).query(Recomendacion.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Recomendación inexistente o inactiva."));
        bloquearPregunta(anterior.preguntaId());
        return anterior;
    }

    private void retirarRecomendacion(int id) {
        if (jdbc.sql("UPDATE recomendaciones SET activa = FALSE WHERE id = ? AND activa").param(id).update() == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La recomendación cambió durante la operación.");
        }
    }

    private Recomendacion insertarRecomendacion(int pregunta, String texto, Integer anterior) {
        int id = jdbc.sql("SELECT NEXT VALUE FOR nueva_recomendacion").query(Integer.class).single();
        jdbc.sql("INSERT INTO recomendaciones (id, pregunta_id, texto, anterior) VALUES (?, ?, ?, ?)")
                .params(id, pregunta, texto, anterior).update();
        return new Recomendacion(id, pregunta, texto);
    }

    private static String texto(JsonNode cuerpo, int campos) {
        var valor = cuerpo.path("texto");
        if (cuerpo.size() != campos || !valor.isTextual()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Campos inválidos. Envía texto y solo al crear una recomendación incluye preguntaId.");
        }
        String texto = valor.textValue().strip();
        if (texto.isBlank() || texto.length() > 512) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El texto debe tener entre 1 y 512 caracteres.");
        }
        return texto;
    }
}
