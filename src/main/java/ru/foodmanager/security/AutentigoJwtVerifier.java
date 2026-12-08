package ru.foodmanager.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.KeyFactory;
import java.security.interfaces.ECPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.text.ParseException;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/** Verifies Autentigo access tokens without holding signing keys. */
@Component
public final class AutentigoJwtVerifier {
    private final String issuer;
    private final ECPublicKey publicKey;

    AutentigoJwtVerifier(@Value("${auth.autentigo-issuer:autentigo}") String issuer,
                         @Value("${auth.autentigo-public-key-pem:}") String publicKeyPem) {
        this.issuer = issuer;
        this.publicKey = publicKeyPem.isBlank() ? null : parsePublicKey(publicKeyPem);
    }

    public Claims verify(String token) {
        try {
            if (publicKey == null) throw new IllegalArgumentException("Autentigo verification key is not configured");
            var jwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.ES256.equals(jwt.getHeader().getAlgorithm())
                    || !jwt.verify(new ECDSAVerifier(publicKey))) {
                throw new IllegalArgumentException("Invalid access token signature");
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            if (!issuer.equals(claims.getIssuer()) || claims.getSubject() == null
                    || claims.getExpirationTime() == null
                    || !claims.getExpirationTime().toInstant().isAfter(Instant.now())) {
                throw new IllegalArgumentException("Invalid access token claims");
            }
            return new Claims(UUID.fromString(claims.getSubject()), claims.getExpirationTime().toInstant());
        } catch (ParseException | JOSEException | IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid access token", e);
        }
    }

    private static ECPublicKey parsePublicKey(String pem) {
        try {
            String base64 = pem.replace("\\n", "\n").replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "");
            byte[] der = Base64.getMimeDecoder().decode(base64);
            return (ECPublicKey) KeyFactory.getInstance("EC")
                    .generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException("AUTH_AUTENTIGO_PUBLIC_KEY_PEM must contain an EC public key", e);
        }
    }

    public record Claims(UUID subject, Instant expiresAt) {}
}
