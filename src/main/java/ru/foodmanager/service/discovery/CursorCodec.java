package ru.foodmanager.service.discovery;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

final class CursorCodec {
    private static final String ALGORITHM = "HmacSHA256";
    private static final int MAX_LENGTH = 4096;
    private final byte[] secret = new SecureRandom().generateSeed(32);

    String sign(UUID user, String prefix, int position, String suffix) {
        String payload = prefix + position + suffix;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(bytes(payload + "|" + signature(user, payload)));
    }

    String[] verify(UUID user, String cursor, int fieldCount) {
        if (cursor.length() > MAX_LENGTH) throw new IllegalArgumentException("Oversized cursor");
        String decoded = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        int separator = decoded.lastIndexOf('|');
        if (separator < 0) throw new IllegalArgumentException("Missing cursor signature");

        String payload = decoded.substring(0, separator);
        String actual = decoded.substring(separator + 1);
        if (!MessageDigest.isEqual(bytes(actual), bytes(signature(user, payload)))) {
            throw new IllegalArgumentException("Invalid cursor signature");
        }

        String[] fields = payload.split("\\|", -1);
        if (fields.length != fieldCount) throw new IllegalArgumentException("Unexpected cursor fields");
        return fields;
    }

    private String signature(UUID user, String payload) {
        try {
            var mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(bytes(user + "|" + payload)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot sign discovery cursor", e);
        }
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
