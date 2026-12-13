package com.example.tiotec.usuarios;

import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.spec.SecretKeySpec;

final class ClaveJwtPrueba {
    private static final byte[] CLAVE = new SecureRandom().generateSeed(32);
    static final String INTERNO = Base64.getEncoder().encodeToString(new SecureRandom().generateSeed(32));

    static String argumentoInterno() {
        return "--TIOTEC_INTERNAL_TOKEN=" + INTERNO;
    }

    static String argumento() {
        return "--TIOTEC_JWT_SECRET=" + Base64.getEncoder().encodeToString(CLAVE);
    }

    static SecretKeySpec clave() {
        return new SecretKeySpec(CLAVE, "HmacSHA256");
    }
}
