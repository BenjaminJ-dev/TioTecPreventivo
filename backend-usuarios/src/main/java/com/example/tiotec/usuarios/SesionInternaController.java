package com.example.tiotec.usuarios;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SesionInternaController {
    private final byte[] credencial;
    private final AsignacionesService asignaciones;

    public SesionInternaController(@Value("${TIOTEC_INTERNAL_TOKEN}") String token,
                                   @Value("${TIOTEC_JWT_SECRET}") String firma, AsignacionesService asignaciones) {
        this.asignaciones = asignaciones;
        if (!token.matches("[!-~]{32,}") || token.equals(firma)) {
            throw new IllegalArgumentException("Configura una credencial interna independiente de al menos 32 caracteres.");
        }
        credencial = token.getBytes(StandardCharsets.US_ASCII);
    }

    public record Sesion(UUID id, String rol, boolean activo) {}

    @PostMapping("/internal/v1/sesiones/validar")
    public ResponseEntity<Sesion> validar(HttpServletRequest solicitud, @AuthenticationPrincipal Usuario actual) {
        if (!autorizado(solicitud)) {
            return ResponseEntity.status(403).build();
        }
        // Spring Security solo construye el principal para una cuenta activa y una sesión vigente.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Sesion(actual.id(), actual.rol(), true));
    }

    public record Asignado(UUID id, String nombre) {}
    public record Asignados(UUID supervisorId, List<Asignado> usuarios) {}

    @GetMapping("/internal/v1/supervision/me/asignados")
    public ResponseEntity<Asignados> asignados(HttpServletRequest solicitud, @AuthenticationPrincipal Usuario actual) {
        if (!autorizado(solicitud)) return ResponseEntity.status(403).build();
        var usuarios = asignaciones.asignados(actual.id()).stream()
                .map(u -> new Asignado(u.id(), u.nombre())).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Asignados(actual.id(), usuarios));
    }

    private boolean autorizado(HttpServletRequest solicitud) {
        String recibido = solicitud.getHeader("X-TioTec-Internal-Token");
        return recibido != null && MessageDigest.isEqual(credencial, recibido.getBytes(StandardCharsets.UTF_8));
    }
}
