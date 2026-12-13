package com.example.tiotec.usuarios;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class RecuperacionController {
    private final RecuperacionService servicio;

    public RecuperacionController(RecuperacionService servicio) {
        this.servicio = servicio;
    }

    @PostMapping("/recuperar")
    public ResponseEntity<Map<String, String>> recuperar(@RequestBody JsonNode datos) {
        String correo = datos.path("correo").textValue();
        if (correo != null && !correo.isBlank() && correo.length() <= 254) {
            servicio.solicitar(Usuario.normalizarCorreo(correo));
        }
        return ResponseEntity.accepted().body(Map.of("mensaje",
                "Si el correo está registrado, recibirás un código para restablecer tu contraseña."));
    }

    @PostMapping("/restablecer")
    public ResponseEntity<Map<String, String>> restablecer(@RequestBody JsonNode datos) {
        String token = datos.path("token").textValue();
        String clave = datos.path("nuevaContrasena").textValue();
        if (!Contrasena.valida(clave)) {
            return ResponseEntity.badRequest().body(Map.of("error", Contrasena.REQUISITOS));
        }
        if (!servicio.restablecer(token, clave)) {
            return ResponseEntity.badRequest().body(Map.of("error", "El código es inválido o ha vencido."));
        }
        return ResponseEntity.ok(Map.of("mensaje", "Contraseña actualizada. Inicia sesión nuevamente."));
    }
}
