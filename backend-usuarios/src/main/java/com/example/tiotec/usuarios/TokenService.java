package com.example.tiotec.usuarios;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

@Service
public class TokenService {
    static final String EMISOR = "backend-usuarios";
    private static final Duration VIGENCIA = Duration.ofHours(1);
    private final NimbusJwtEncoder encoder;

    public TokenService(SecretKey clave) {
        encoder = new NimbusJwtEncoder(new ImmutableSecret<>(clave));
    }

    public String emitir(UUID id, String rol, long version) {
        Instant ahora = Instant.now();
        var claims = JwtClaimsSet.builder()
                .issuer(EMISOR)
                .subject(id.toString())
                .claim("rol", rol)
                .claim("ver", version)
                .issuedAt(ahora)
                .expiresAt(ahora.plus(VIGENCIA))
                .build();
        var cabecera = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(cabecera, claims)).getTokenValue();
    }
}
