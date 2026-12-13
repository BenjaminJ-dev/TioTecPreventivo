package com.example.tiotec.usuarios;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LoginController {
    private final LoginService login;

    public LoginController(LoginService login) {
        this.login = login;
    }

    @PostMapping("/api/v1/auth/login")
    public ResponseEntity<?> iniciar(@RequestBody JsonNode datos) {
        String correo = datos.path("correo").textValue();
        String clave = datos.path(datos.has("contraseña") ? "contraseña" : "contrasena").textValue();
        if (correo == null || clave == null || (datos.has("contraseña") && datos.has("contrasena"))) {
            return ResponseEntity.badRequest().body(Map.of("error", "Envía correo y contraseña como texto."));
        }
        var sesion = login.iniciar(correo, clave);
        if (sesion.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Correo o contraseña incorrectos."));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(sesion.get());
    }
}
