package com.example.tiotec.usuarios;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class RecuperacionService {
    private static final Logger LOG = LoggerFactory.getLogger(RecuperacionService.class);
    private static final int MINUTOS = 15;
    private final SecureRandom aleatorio = new SecureRandom();
    private final JdbcClient jdbc;
    private final BCryptPasswordEncoder bcrypt;
    private final Optional<MailSender> correo;
    private final String remitente;

    public RecuperacionService(JdbcClient jdbc, BCryptPasswordEncoder bcrypt, Optional<MailSender> correo,
                               @Value("${TIOTEC_MAIL_FROM:}") String remitente) {
        this.jdbc = jdbc;
        this.bcrypt = bcrypt;
        this.correo = correo;
        this.remitente = remitente;
    }

    @Async
    public void solicitar(String destinatario) {
        if (correo.isEmpty() || remitente.isBlank()) {
            LOG.warn("Falta configurar SMTP o el remitente de recuperación.");
            return;
        }
        byte[] bytes = new byte[32];
        aleatorio.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        byte[] hash = hashToken(token);
        int filas = jdbc.sql("""
                UPDATE usuarios SET recuperacion_hash = ?,
                    recuperacion_expira = DATEADD('MINUTE', ?, CURRENT_TIMESTAMP)
                WHERE correo = ? AND activo
                """).params(hash, MINUTOS, destinatario).update();
        if (filas == 0) return;

        var mensaje = new SimpleMailMessage();
        mensaje.setFrom(remitente);
        mensaje.setTo(destinatario);
        mensaje.setSubject("TíoTec Preventivo — Recuperación de contraseña");
        mensaje.setText("""
                Usa este código en TíoTec Preventivo para restablecer tu contraseña.
                Caduca en %d minutos y solo se puede utilizar una vez.

                %s

                Si no solicitaste el cambio, ignora este mensaje.
                """.formatted(MINUTOS, token));
        try {
            correo.get().send(mensaje);
        } catch (MailException fallo) {
            // No registrar la excepción SMTP, ya que puede incluir el mensaje completo.
            LOG.warn("No se pudo enviar el correo de recuperación.");
            jdbc.sql("UPDATE usuarios SET recuperacion_hash = NULL, recuperacion_expira = NULL WHERE recuperacion_hash = ?")
                    .param(hash).update();
        }
    }

    public boolean restablecer(String token, String clave) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) return false;
        byte[] hash = hashToken(token);
        boolean vigente = jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM usuarios
                    WHERE activo AND recuperacion_hash = ? AND recuperacion_expira > CURRENT_TIMESTAMP)
                """).param(hash).query(Boolean.class).single();
        if (!vigente) return false;

        // Revalidar al escribir: dos solicitudes simultáneas solo pueden consumir el código una vez.
        return jdbc.sql("""
                UPDATE usuarios SET password_hash = ?, version_sesion = version_sesion + 1,
                    recuperacion_hash = NULL, recuperacion_expira = NULL
                WHERE activo AND recuperacion_hash = ? AND recuperacion_expira > CURRENT_TIMESTAMP
                """).params(bcrypt.encode(clave), hash).update() == 1;
    }

    private static byte[] hashToken(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
