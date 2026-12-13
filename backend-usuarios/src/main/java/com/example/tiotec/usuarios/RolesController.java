package com.example.tiotec.usuarios;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RolesController {
    private final JdbcClient jdbc;

    public RolesController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/v1/roles")
    public List<Rol> listar() {
        return jdbc.sql("SELECT id, nombre, descripcion FROM roles ORDER BY id")
                .query(Rol.class)
                .list();
    }

    public record Rol(int id, String nombre, String descripcion) {}
}
