package com.microlift.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import java.io.ByteArrayOutputStream;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import java.util.Map;

/**
 * The RSA key pair that signs access tokens. Only the auth service holds the private half;
 * every other service verifies tokens with the public half, published as a JWK set.
 */
public final class JwtKeys {

    private static final int MINIMUM_BITS = 2048;

    private final RSAKey rsaKey;

    private JwtKeys(RSAKey rsaKey) {
        this.rsaKey = rsaKey;
    }

    /**
     * Reads an RSA private key in DER form, Base64 encoded on one line. Both layouts OpenSSL
     * writes are accepted: PKCS#8 and the older PKCS#1 ("traditional") one. Create a key with:
     * {@code openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -outform DER | base64 -w0}
     */
    public static JwtKeys fromBase64Pkcs8(String base64) {
        try {
            byte[] der = Base64.getMimeDecoder().decode(base64.trim());
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            RSAPrivateCrtKey privateKey = (RSAPrivateCrtKey) readPrivateKey(keyFactory, der);
            RSAPublicKey publicKey = (RSAPublicKey) keyFactory.generatePublic(
                    new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
            return of(publicKey, privateKey);
        } catch (GeneralSecurityException | IllegalArgumentException | ClassCastException e) {
            // The cause is deliberately not included: it could echo key material into a log.
            throw new IllegalStateException("The token signing key is not a Base64 RSA private key (PKCS#8 or PKCS#1 DER).");
        }
    }

    private static PrivateKey readPrivateKey(KeyFactory keyFactory, byte[] der) throws InvalidKeySpecException {
        try {
            return keyFactory.generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (InvalidKeySpecException notPkcs8) {
            return keyFactory.generatePrivate(new PKCS8EncodedKeySpec(wrapPkcs1(der)));
        }
    }

    /**
     * Puts a PKCS#1 RSA key inside a PKCS#8 envelope, which is the only layout the JDK reads:
     * {@code SEQUENCE { INTEGER 0, SEQUENCE { rsaEncryption, NULL }, OCTET STRING { key } }}.
     */
    private static byte[] wrapPkcs1(byte[] pkcs1) {
        byte[] version = {0x02, 0x01, 0x00};
        byte[] rsaAlgorithm = {0x30, 0x0D, 0x06, 0x09, 0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D,
            0x01, 0x01, 0x01, 0x05, 0x00};
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(version);
        body.writeBytes(rsaAlgorithm);
        body.write(0x04);
        body.writeBytes(derLength(pkcs1.length));
        body.writeBytes(pkcs1);
        ByteArrayOutputStream envelope = new ByteArrayOutputStream();
        envelope.write(0x30);
        envelope.writeBytes(derLength(body.size()));
        envelope.writeBytes(body.toByteArray());
        return envelope.toByteArray();
    }

    private static byte[] derLength(int length) {
        if (length < 0x80) {
            return new byte[] {(byte) length};
        }
        if (length < 0x100) {
            return new byte[] {(byte) 0x81, (byte) length};
        }
        return new byte[] {(byte) 0x82, (byte) (length >> 8), (byte) length};
    }

    /** A fresh key pair, for tests. Tokens signed with it are worthless after the JVM stops. */
    public static JwtKeys generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(MINIMUM_BITS);
            KeyPair pair = generator.generateKeyPair();
            return of((RSAPublicKey) pair.getPublic(), (RSAPrivateCrtKey) pair.getPrivate());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JwtKeys of(RSAPublicKey publicKey, RSAPrivateCrtKey privateKey) {
        if (publicKey.getModulus().bitLength() < MINIMUM_BITS) {
            throw new IllegalStateException("The token signing key must be at least " + MINIMUM_BITS + " bits.");
        }
        try {
            return new JwtKeys(new RSAKey.Builder(publicKey).privateKey(privateKey)
                    .keyUse(KeyUse.SIGNATURE).algorithm(JWSAlgorithm.RS256).keyIDFromThumbprint().build());
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    public RSAPublicKey publicKey() {
        try {
            return rsaKey.toRSAPublicKey();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Private and public parts, for signing. Never serialize this. */
    JWKSet signingKeys() {
        return new JWKSet(rsaKey);
    }

    /** The public part only, in the JSON shape other services download. */
    public Map<String, Object> publicJwkSet() {
        return new JWKSet(rsaKey).toPublicJWKSet().toJSONObject();
    }

    /** The private key as accepted by {@link #fromBase64Pkcs8(String)}. Used by tests. */
    public String toBase64Pkcs8() {
        try {
            return Base64.getEncoder().encodeToString(rsaKey.toRSAPrivateKey().getEncoded());
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public String toString() {
        return "JwtKeys[kid=" + rsaKey.getKeyID() + "]";
    }
}
