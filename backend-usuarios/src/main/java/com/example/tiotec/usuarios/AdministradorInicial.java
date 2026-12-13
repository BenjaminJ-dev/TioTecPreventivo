package com.example.tiotec.usuarios;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
@DependsOnDatabaseInitialization
class AdministradorInicial {
    AdministradorInicial(JdbcClient jdbc, @Value("${TIOTEC_ADMIN_INICIAL_ID:}") String id) {
        if (id.isBlank()) {
            return;
        }
        UUID usuario = UUID.fromString(id.strip());
        int filas = jdbc.sql("""
                UPDATE usuarios SET rol_id = (SELECT id FROM roles WHERE nombre = 'ADMINISTRADOR')
                WHERE id = ? AND activo AND rol_id = (SELECT id FROM roles WHERE nombre = 'USUARIO')
                AND NOT EXISTS (
                    SELECT 1 FROM usuarios u JOIN roles r ON r.id = u.rol_id
                    WHERE r.nombre = 'ADMINISTRADOR'
                )
                """).param(usuario).update();
        if (filas == 0 && !jdbc.sql("SELECT EXISTS(SELECT 1 FROM usuarios WHERE id = ?)")
                .param(usuario).query(Boolean.class).single()) {
            throw new IllegalStateException("TIOTEC_ADMIN_INICIAL_ID no identifica una cuenta existente.");
        }
    }
}
