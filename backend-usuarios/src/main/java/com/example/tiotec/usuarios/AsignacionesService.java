package com.example.tiotec.usuarios;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AsignacionesService {
    private static final String CONSULTA = """
            SELECT id, supervisor_id, usuario_id, asignado_por, fecha_asignacion, activa, fecha_revocacion
            FROM asignaciones
            """;
    private final JdbcClient jdbc;
    private final UsuariosService usuarios;

    public AsignacionesService(JdbcClient jdbc, UsuariosService usuarios) {
        this.jdbc = jdbc;
        this.usuarios = usuarios;
    }

    public record Asignacion(UUID id, UUID supervisorId, UUID usuarioId, UUID asignadoPor,
                             OffsetDateTime fechaAsignacion, boolean activa, OffsetDateTime fechaRevocacion) {}

    public record UsuarioAsignado(UUID id, String nombre, String apellido) {}

    public List<Asignacion> listar() {
        return jdbc.sql(CONSULTA + " ORDER BY fecha_asignacion DESC, id")
                .query(Asignacion.class).list();
    }

    @Transactional
    public Asignacion crear(UUID actor, UUID supervisorId, UUID usuarioId) {
        usuarios.bloquearAdministracion(actor);
        var supervisor = usuarios.consultar(supervisorId);
        var usuario = usuarios.consultar(usuarioId);
        if (!supervisor.activo() || !usuario.activo()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ambas cuentas deben estar activas.");
        }
        if (!supervisor.rol().equals("SUPERVISOR") || !usuario.rol().equals("USUARIO")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Los roles deben ser SUPERVISOR y USUARIO.");
        }
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("INSERT INTO asignaciones (id, supervisor_id, usuario_id, asignado_por) VALUES (?, ?, ?, ?)")
                    .params(id, supervisorId, usuarioId, actor).update();
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La asignación ya está activa.");
        }
        return jdbc.sql(CONSULTA + " WHERE id = ?").param(id).query(Asignacion.class).single();
    }

    @Transactional
    public void retirar(UUID actor, UUID id) {
        usuarios.bloquearAdministracion(actor);
        int filas = jdbc.sql("""
                UPDATE asignaciones SET activa = FALSE, fecha_revocacion = CURRENT_TIMESTAMP
                WHERE id = ? AND activa
                """).param(id).update();
        if (filas == 0 && !jdbc.sql("SELECT EXISTS(SELECT 1 FROM asignaciones WHERE id = ?)")
                .param(id).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    public List<UsuarioAsignado> asignados(UUID supervisorId) {
        return jdbc.sql("""
                SELECT u.id, u.nombre, u.apellido
                FROM asignaciones a
                JOIN usuarios u ON u.id = a.usuario_id
                JOIN roles r ON r.id = u.rol_id
                WHERE a.supervisor_id = ? AND a.activa AND u.activo AND r.nombre = 'USUARIO'
                ORDER BY u.apellido, u.nombre, u.id
                """).param(supervisorId).query(UsuarioAsignado.class).list();
    }
}
