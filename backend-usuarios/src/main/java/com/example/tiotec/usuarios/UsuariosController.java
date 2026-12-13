package com.example.tiotec.usuarios;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/usuarios")
public class UsuariosController {
    private static final Set<String> CAMPOS = Set.of("nombre", "apellido", "correo");
    private final UsuariosService usuarios;
    private final Validator validator;

    public UsuariosController(UsuariosService usuarios, Validator validator) {
        this.usuarios = usuarios;
        this.validator = validator;
    }

    @GetMapping("/me")
    public Usuario perfil(@AuthenticationPrincipal Usuario actual) {
        return actual;
    }

    @PutMapping("/me")
    public ResponseEntity<?> editar(@AuthenticationPrincipal Usuario actual,
                                    @RequestBody Map<String, JsonNode> cuerpo) {
        if (!CAMPOS.containsAll(cuerpo.keySet())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Solo puedes editar nombre, apellido y correo."));
        }
        var datos = DatosPerfil.leer(cuerpo);
        var errores = datos.errores(validator);
        if (!errores.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("errores", errores));
        }
        return ResponseEntity.ok(usuarios.actualizarPerfil(actual.id(), datos));
    }

    @GetMapping
    public List<Usuario> listar() {
        return usuarios.listar();
    }

    @GetMapping("/{id}")
    public UsuariosService.Cuenta consultar(@PathVariable UUID id) {
        return usuarios.consultar(id);
    }

    @PutMapping("/{id}/estado")
    public ResponseEntity<?> cambiarEstado(@AuthenticationPrincipal Usuario actual, @PathVariable UUID id,
                                          @RequestBody Map<String, JsonNode> cuerpo) {
        if (!cuerpo.keySet().equals(Set.of("activo")) || !cuerpo.get("activo").isBoolean()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Envía activo como true o false."));
        }
        return ResponseEntity.ok(usuarios.cambiarEstado(actual.id(), id, cuerpo.get("activo").booleanValue()));
    }

    @PutMapping("/{id}/rol")
    public ResponseEntity<?> cambiarRol(@AuthenticationPrincipal Usuario actual, @PathVariable UUID id,
                                        @RequestBody Map<String, JsonNode> cuerpo) {
        if (!cuerpo.keySet().equals(Set.of("rol")) || !cuerpo.get("rol").isTextual()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Envía únicamente el nombre del rol."));
        }
        return ResponseEntity.ok(usuarios.cambiarRol(actual.id(), id, cuerpo.get("rol").textValue()));
    }

    @ExceptionHandler(DuplicateKeyException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, String> correoDuplicado() {
        return Map.of("error", "El correo ya está registrado.");
    }
}
