package com.example.tiotec.usuarios;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class UsuariosService {
    private static final String CONSULTA = """
            SELECT u.id, u.nombre, u.apellido, u.correo, r.nombre AS rol
            FROM usuarios u JOIN roles r ON r.id = u.rol_id
            """;
    private final JdbcClient jdbc;

    public UsuariosService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Usuario> buscar(UUID id) {
        return jdbc.sql(CONSULTA + " WHERE u.id = ?").param(id).query(Usuario.class).optional();
    }

    public Optional<Usuario> buscarSesion(UUID id, long version) {
        return jdbc.sql(CONSULTA + " WHERE u.id = ? AND u.activo AND u.version_sesion = ?")
                .params(id, version).query(Usuario.class).optional();
    }

    public List<Usuario> listar() {
        return jdbc.sql(CONSULTA + " ORDER BY u.correo").query(Usuario.class).list();
    }

    public record Cuenta(UUID id, String nombre, String apellido, String correo, String rol, boolean activo) {}

    public Cuenta consultar(UUID id) {
        return jdbc.sql("""
                SELECT u.id, u.nombre, u.apellido, u.correo, r.nombre AS rol, u.activo
                FROM usuarios u JOIN roles r ON r.id = u.rol_id WHERE u.id = ?
                """).param(id).query(Cuenta.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @Transactional
    public Usuario actualizarPerfil(UUID id, DatosPerfil datos) {
        jdbc.sql("""
                UPDATE usuarios SET nombre = ?, apellido = ?,
                    recuperacion_hash = CASE WHEN correo = ? THEN recuperacion_hash END,
                    recuperacion_expira = CASE WHEN correo = ? THEN recuperacion_expira END,
                    correo = ? WHERE id = ?
                """).params(datos.nombre(), datos.apellido(), datos.correo(), datos.correo(), datos.correo(), id)
                .update();
        return buscar(id).orElseThrow();
    }

    // Compartir el bloqueo entre cambios administrativos evita asignar mientras se revoca un rol.
    void bloquearAdministracion(UUID actor) {
        int admin = jdbc.sql("SELECT id FROM roles WHERE nombre = 'ADMINISTRADOR' FOR UPDATE")
                .query(Integer.class).single();
        if (!jdbc.sql("SELECT EXISTS(SELECT 1 FROM usuarios WHERE id = ? AND rol_id = ? AND activo)")
                .params(actor, admin).query(Boolean.class).single()) {
            throw new AccessDeniedException("Se requiere un administrador.");
        }
    }

    @Transactional
    public Cuenta cambiarEstado(UUID actor, UUID destino, boolean activo) {
        if (actor.equals(destino) && !activo) {
            throw new AccessDeniedException("No puedes desactivar tu propia cuenta.");
        }
        bloquearAdministracion(actor);
        Cuenta actual = consultar(destino);
        if (actual.activo() == activo) return actual;
        jdbc.sql("UPDATE usuarios SET activo = ? WHERE id = ?").params(activo, destino).update();
        if (!activo) {
            revocarSesiones(destino);
            retirarAsignaciones(destino);
        }
        return consultar(destino);
    }

    @Transactional
    public Usuario cambiarRol(UUID actor, UUID destino, String rol) {
        if (actor.equals(destino)) {
            throw new AccessDeniedException("No puedes modificar tu propio rol.");
        }
        bloquearAdministracion(actor);
        Usuario anterior = buscar(destino).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (anterior.rol().equals(rol)) return anterior;
        int rolId = jdbc.sql("SELECT id FROM roles WHERE nombre = ?").param(rol)
                .query(Integer.class).optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
        jdbc.sql("UPDATE usuarios SET rol_id = ? WHERE id = ?").params(rolId, destino).update();
        retirarAsignaciones(destino);
        if (anterior.rol().equals("SUPERVISOR")) {
            revocarSesiones(destino);
        }
        return buscar(destino).orElseThrow();
    }

    private void revocarSesiones(UUID id) {
        jdbc.sql("""
                UPDATE usuarios SET version_sesion = version_sesion + 1,
                    recuperacion_hash = NULL, recuperacion_expira = NULL WHERE id = ?
                """).param(id).update();
    }

    private void retirarAsignaciones(UUID id) {
        jdbc.sql("""
                UPDATE asignaciones SET activa = FALSE, fecha_revocacion = CURRENT_TIMESTAMP
                WHERE activa AND (supervisor_id = ? OR usuario_id = ?)
                """).params(id, id).update();
    }
}
