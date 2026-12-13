package com.example.tiotec.backend;

import com.example.tiotec.backend.ValidadorSesion.Asignado;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/supervision/me")
public class SupervisionController {
    private final ValidadorSesion sesiones;
    private final JdbcClient jdbc;

    public SupervisionController(ValidadorSesion sesiones, JdbcClient jdbc) {
        this.sesiones = sesiones;
        this.jdbc = jdbc;
    }

    public record Progreso(String nombre, String nivelRiesgo, int preguntasRespondidas, int preguntasTotal,
                           int accionesCompletadas, int accionesPendientes, int porcentajeAvance) {}

    @GetMapping("/progreso")
    public List<Progreso> listar(BearerTokenAuthentication sesion) {
        return resumir(sesiones.asignados(sesion));
    }

    @GetMapping("/usuarios/{usuarioId}/progreso")
    public Progreso consultar(BearerTokenAuthentication sesion, @PathVariable UUID usuarioId) {
        var asignado = sesiones.asignados(sesion).stream().filter(u -> u.id().equals(usuarioId))
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        return resumir(List.of(asignado)).get(0);
    }

    private List<Progreso> resumir(List<Asignado> usuarios) {
        if (usuarios.isEmpty()) return List.of();
        int total = jdbc.sql("SELECT COUNT(*) FROM preguntas WHERE activa").query(Integer.class).single();
        Map<UUID, Conteo> conteos = jdbc.sql("""
                SELECT r.usuario_id, COUNT(*) AS respondidas,
                       COUNT(*) FILTER (WHERE NOT r.respuesta) AS negativas,
                       COUNT(*) FILTER (WHERE NOT r.respuesta AND c.id IS NOT NULL) AS aplicables,
                       COUNT(*) FILTER (WHERE NOT r.respuesta AND a.completada) AS completadas
                FROM respuestas_usuario r
                JOIN preguntas p ON p.id = r.pregunta_id AND p.activa
                LEFT JOIN recomendaciones c ON c.pregunta_activa = p.id
                LEFT JOIN acciones_usuario a ON a.usuario_id = r.usuario_id AND a.id = c.id
                WHERE r.usuario_id IN (:ids)
                GROUP BY r.usuario_id
                """).param("ids", usuarios.stream().map(Asignado::id).toList())
                .query(Conteo.class).list().stream().collect(Collectors.toMap(Conteo::usuarioId, Function.identity()));
        return usuarios.stream().map(u -> conteos.getOrDefault(u.id(), new Conteo(u.id(), 0, 0, 0, 0))
                .resumen(u.nombre(), total)).toList();
    }

    private record Conteo(UUID usuarioId, int respondidas, int negativas, int aplicables, int completadas) {
        Progreso resumen(String nombre, int total) {
            String riesgo = respondidas < total || total == 0 ? "Sin evaluar" : switch (negativas) {
                case 0 -> "Nulo";
                case 1 -> "Bajo";
                case 2 -> "Medio";
                default -> "Alto";
            };
            int avance = total == 0 ? 0 : (int) Math.round(100.0 * (respondidas + completadas) / (total + aplicables));
            return new Progreso(nombre, riesgo, respondidas, total, completadas, aplicables - completadas, avance);
        }
    }
}
