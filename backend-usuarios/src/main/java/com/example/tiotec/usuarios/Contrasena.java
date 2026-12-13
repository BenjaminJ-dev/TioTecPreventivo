package com.example.tiotec.usuarios;

import java.nio.charset.StandardCharsets;

final class Contrasena {
    static final String REQUISITOS = "Usa al menos 8 caracteres y como máximo 72 bytes en UTF-8.";

    private Contrasena() {}

    static boolean valida(String clave) {
        return clave != null && !clave.isBlank() && clave.codePointCount(0, clave.length()) >= 8
                && clave.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
