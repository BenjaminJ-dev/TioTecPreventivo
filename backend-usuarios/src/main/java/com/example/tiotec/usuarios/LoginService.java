package com.example.tiotec.usuarios;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class LoginService {
    private final JdbcClient jdbc;
    private final BCryptPasswordEncoder bcrypt;
    private final TokenService tokens;
    private final String hashAlternativo;

    public LoginService(JdbcClient jdbc, BCryptPasswordEncoder bcrypt, TokenService tokens) {
        this.jdbc = jdbc;
        this.bcrypt = bcrypt;
        this.tokens = tokens;
        // Ejecutar BCrypt también cuando el correo no existe.
        this.hashAlternativo = bcrypt.encode(UUID.randomUUID().toString());
    }

    public Optional<Sesion> iniciar(String correo, String clave) {
        if (correo.isBlank() || clave.isBlank() || clave.getBytes(StandardCharsets.UTF_8).length > 72) {
            return Optional.empty();
        }
        var cuenta = jdbc.sql("""
                SELECT u.id, u.nombre, u.correo, r.nombre AS rol, u.password_hash, u.version_sesion
                FROM usuarios u JOIN roles r ON r.id = u.rol_id
                WHERE u.correo = ? AND u.activo
                """)
                .param(Usuario.normalizarCorreo(correo))
                .query((rs, fila) -> new Cuenta(
                        new Perfil(rs.getObject("id", UUID.class), rs.getString("nombre"),
                                rs.getString("correo"), rs.getString("rol")),
                        rs.getString("password_hash"), rs.getLong("version_sesion")))
                .optional();
        if (!bcrypt.matches(clave, cuenta.map(Cuenta::hash).orElse(hashAlternativo))) {
            return Optional.empty();
        }
        return cuenta.map(datos -> {
            Perfil perfil = datos.perfil();
            return new Sesion(tokens.emitir(perfil.id(), perfil.rol(), datos.version()), perfil);
        });
    }

    private record Cuenta(Perfil perfil, String hash, long version) {}
    public record Perfil(UUID id, String nombre, String correo, String rol) {}
    public record Sesion(String token, Perfil usuario) {}
}
