package com.example.tiotec.usuarios;

import java.util.Locale;
import java.util.UUID;

public record Usuario(UUID id, String nombre, String apellido, String correo, String rol) {
    static String normalizarCorreo(String correo) {
        return correo.strip().toLowerCase(Locale.ROOT);
    }
}
