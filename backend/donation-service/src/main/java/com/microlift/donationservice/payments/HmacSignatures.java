package com.microlift.donationservice.payments;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * HMAC-SHA256 signatures in lower-case hex, as the payment gateway produces them. A
 * signature proves that a message came from someone holding the shared secret and was not
 * altered on the way.
 */
public final class HmacSignatures {

    private static final String ALGORITHM = "HmacSHA256";

    private HmacSignatures() {
    }

    public static String sign(byte[] message, String secret) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(message));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String sign(String message, String secret) {
        return sign(message.getBytes(StandardCharsets.UTF_8), secret);
    }

    /**
     * Whether a presented signature is the right one. The comparison takes the same time
     * wherever the first difference is, so its duration tells an attacker nothing.
     */
    public static boolean matches(byte[] message, String secret, String presentedSignature) {
        if (presentedSignature == null || presentedSignature.isBlank()) {
            return false;
        }
        byte[] expected = sign(message, secret).getBytes(StandardCharsets.UTF_8);
        byte[] presented = presentedSignature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, presented);
    }
}
