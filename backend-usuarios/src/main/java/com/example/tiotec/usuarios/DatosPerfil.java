package com.example.tiotec.usuarios;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.TreeMap;

record DatosPerfil(
            @Size(max = 100, message = "Máximo 100 caracteres.")
            @Pattern(regexp = NOMBRE, message = "Ingresa un nombre válido.") String nombre,
            @Size(max = 100, message = "Máximo 100 caracteres.")
            @Pattern(regexp = NOMBRE, message = "Ingresa un apellido válido.") String apellido,
            @NotBlank(message = "El correo es obligatorio.")
            @Size(max = 254, message = "Máximo 254 caracteres.")
            @Email(regexp = ".+@.+\\..+", message = "Ingresa un correo válido.") String correo) {
    private static final String NOMBRE = "\\p{L}[\\p{L}\\p{M} .’'-]*";

    static DatosPerfil leer(Map<String, JsonNode> cuerpo) {
        return new DatosPerfil(normalizarNombre(texto(cuerpo, "nombre")),
                normalizarNombre(texto(cuerpo, "apellido")),
                Usuario.normalizarCorreo(texto(cuerpo, "correo")));
    }

    Map<String, String> errores(Validator validator) {
        var errores = new TreeMap<String, String>();
        for (var fallo : validator.validate(this)) {
            errores.put(fallo.getPropertyPath().toString(), fallo.getMessage());
        }
        return errores;
    }

    static String texto(Map<String, JsonNode> cuerpo, String campo) {
        JsonNode valor = cuerpo.get(campo);
        return valor != null && valor.isTextual() ? valor.textValue() : "";
    }

    private static String normalizarNombre(String nombre) {
        return nombre.strip().replaceAll("\\p{javaWhitespace}+", " ");
    }
}
