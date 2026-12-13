package com.example.tiotec.backend;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/acciones-preventivas/me")
public class AccionPreventivaController {
    private final JdbcClient jdbc;

    public AccionPreventivaController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @PostMapping
    public ResponseEntity<AccionPreventiva> crear(Principal principal, @Valid @RequestBody AccionPreventiva accion) {
        try {
            int filas = jdbc.sql("INSERT INTO acciones_usuario (usuario_id, id, completada) SELECT ?, id, ? FROM recomendaciones WHERE id = ? AND activa")
                    .params(UUID.fromString(principal.getName()), accion.completada(), accion.id())
                    .update();
            if (filas == 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Recomendación inexistente o inactiva.");
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La acción ya existe.");
        }

        URI ubicacion = URI.create("/api/v1/acciones-preventivas/me/" + accion.id());
        return ResponseEntity.created(ubicacion).body(accion);
    }

    @GetMapping
    public List<AccionPreventiva> listar(Principal principal) {
        return jdbc.sql("SELECT id, completada FROM acciones_usuario WHERE usuario_id = ? AND id IN (SELECT id FROM recomendaciones WHERE activa) ORDER BY id")
                .param(UUID.fromString(principal.getName()))
                .query(AccionPreventiva.class)
                .list();
    }

    @GetMapping("/{id}")
    public AccionPreventiva consultar(Principal principal, @PathVariable int id) {
        return jdbc.sql("SELECT id, completada FROM acciones_usuario WHERE usuario_id = ? AND id IN (SELECT id FROM recomendaciones WHERE activa) AND id = ?")
                .params(UUID.fromString(principal.getName()), id)
                .query(AccionPreventiva.class)
                .optional()
                .orElseThrow(AccionPreventivaController::accionNoEncontrada);
    }

    @PutMapping("/{id}")
    public AccionPreventiva actualizar(Principal principal, @PathVariable int id,
                                       @Valid @RequestBody Actualizacion cambio) {
        int filas = jdbc.sql("UPDATE acciones_usuario SET completada = ? WHERE usuario_id = ? AND id IN (SELECT id FROM recomendaciones WHERE activa) AND id = ?")
                .params(cambio.completada(), UUID.fromString(principal.getName()), id)
                .update();
        if (filas == 0) {
            throw accionNoEncontrada();
        }
        return new AccionPreventiva(id, cambio.completada());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> eliminar(Principal principal, @PathVariable int id) {
        int filas = jdbc.sql("DELETE FROM acciones_usuario WHERE usuario_id = ? AND id IN (SELECT id FROM recomendaciones WHERE activa) AND id = ?")
                .params(UUID.fromString(principal.getName()), id)
                .update();
        if (filas == 0) {
            throw accionNoEncontrada();
        }
        return ResponseEntity.noContent().build();
    }

    private static ResponseStatusException accionNoEncontrada() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "La acción no existe.");
    }

    public record Actualizacion(@NotNull Boolean completada) {}
}
