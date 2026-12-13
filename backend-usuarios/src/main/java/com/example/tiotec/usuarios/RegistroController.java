package com.example.tiotec.usuarios;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Validator;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RegistroController {
    private static final Set<String> CAMPOS = Set.of("nombre", "apellido", "correo", "contrasena", "contraseña");
    private final RegistroService registro;
    private final Validator validator;

    public RegistroController(RegistroService registro, Validator validator) {
        this.registro = registro;
        this.validator = validator;
    }

    @PostMapping("/api/v1/auth/registro")
    public ResponseEntity<?> registrar(@RequestBody Map<String, JsonNode> cuerpo) {
        if (!CAMPOS.containsAll(cuerpo.keySet()) || (cuerpo.containsKey("contrasena") && cuerpo.containsKey("contraseña"))) {
            return ResponseEntity.badRequest().body(Map.of("error",
                    "Envía solo nombre, apellido, correo y contrasena. El servidor asigna el rol."));
        }

        var datos = DatosPerfil.leer(cuerpo);
        var errores = datos.errores(validator);
        String clave = DatosPerfil.texto(cuerpo, cuerpo.containsKey("contraseña") ? "contraseña" : "contrasena");
        if (!Contrasena.valida(clave)) {
            errores.put("contrasena", Contrasena.REQUISITOS);
        }
        if (!errores.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("errores", errores));
        }

        Usuario usuario = registro.registrar(datos.nombre(), datos.apellido(), datos.correo(), clave);
        return ResponseEntity.status(HttpStatus.CREATED).body(usuario);
    }

    private static String texto(Map<String, JsonNode> cuerpo, String campo) {
        JsonNode valor = cuerpo.get(campo);
        return valor != null && valor.isTextual() ? valor.textValue() : "";
    }

    private static String normalizarNombre(String nombre) {
        return nombre.strip().replaceAll("\\p{javaWhitespace}+", " ");
    }

    @ExceptionHandler(DuplicateKeyException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, String> correoDuplicado() {
        return Map.of("error", "El correo ya está registrado.");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> cuerpoInvalido() {
        return Map.of("error", "Envía un objeto JSON válido con los datos de registro.");
    }
}
