package com.example.tiotec.usuarios;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class RegistroService {
    private static final String ROL_PUBLICO = "USUARIO";
    private final JdbcClient jdbc;
    private final BCryptPasswordEncoder bcrypt;

    public RegistroService(JdbcClient jdbc, BCryptPasswordEncoder bcrypt) {
        this.jdbc = jdbc;
        this.bcrypt = bcrypt;
    }

    public Usuario registrar(String nombre, String apellido, String correo, String contrasena) {
        UUID id = UUID.randomUUID();
        int filas = jdbc.sql("""
                INSERT INTO usuarios (id, nombre, apellido, correo, password_hash, rol_id)
                SELECT ?, ?, ?, ?, ?, id FROM roles WHERE nombre = ?
                """)
                .params(id, nombre, apellido, correo, bcrypt.encode(contrasena), ROL_PUBLICO)
                .update();
        if (filas != 1) {
            throw new IllegalStateException("El rol de registro no está disponible.");
        }
        return new Usuario(id, nombre, apellido, correo, ROL_PUBLICO);
    }
}
