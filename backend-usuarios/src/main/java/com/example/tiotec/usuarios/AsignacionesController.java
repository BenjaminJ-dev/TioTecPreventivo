package com.example.tiotec.usuarios;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class AsignacionesController {
    private final AsignacionesService asignaciones;

    public AsignacionesController(AsignacionesService asignaciones) {
        this.asignaciones = asignaciones;
    }

    public record Solicitud(@NotNull UUID supervisorId, @NotNull UUID usuarioId) {}

    @GetMapping("/asignaciones")
    public List<AsignacionesService.Asignacion> listar() {
        return asignaciones.listar();
    }

    @PostMapping("/asignaciones")
    @ResponseStatus(HttpStatus.CREATED)
    public AsignacionesService.Asignacion crear(@AuthenticationPrincipal Usuario actual,
                                                @Valid @RequestBody Solicitud solicitud) {
        return asignaciones.crear(actual.id(), solicitud.supervisorId(), solicitud.usuarioId());
    }

    @DeleteMapping("/asignaciones/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void retirar(@AuthenticationPrincipal Usuario actual, @PathVariable UUID id) {
        asignaciones.retirar(actual.id(), id);
    }

    @GetMapping("/supervision/me/usuarios")
    public List<AsignacionesService.UsuarioAsignado> misUsuarios(@AuthenticationPrincipal Usuario actual) {
        return asignaciones.asignados(actual.id());
    }
}
