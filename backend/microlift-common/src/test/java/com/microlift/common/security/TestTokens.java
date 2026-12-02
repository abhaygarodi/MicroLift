package com.microlift.common.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Access tokens for tests, signed with a key pair generated when the test JVM starts. A
 * service under test trusts them once it uses {@link #decoder()} (see
 * {@link TestJwtDecoderConfig}).
 */
public final class TestTokens {

    private static final RSAKey TRUSTED_KEY = generateKey();
    private static final RSAKey OTHER_KEY = generateKey();

    private TestTokens() {
    }

    /** A decoder that accepts exactly the tokens this class signs with its trusted key. */
    public static JwtDecoder decoder() {
        try {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(TRUSTED_KEY.toRSAPublicKey())
                    .signatureAlgorithm(SignatureAlgorithm.RS256).build();
            decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(JwtClaims.DEFAULT_ISSUER));
            return decoder;
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The public half of the trusted key, for tests that build their own decoder. */
    public static RSAPublicKey publicKey() {
        try {
            return TRUSTED_KEY.toRSAPublicKey();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The trusted public key as a JWK set document, the way the auth service publishes its own. */
    public static String publicJwkSetJson() {
        return new JWKSet(TRUSTED_KEY.toPublicJWK()).toString();
    }

    /** The unique ID ({@code jti}) inside a token, which is what a logout cancels. */
    public static String idOf(String token) {
        try {
            return SignedJWT.parse(token).getJWTClaimsSet().getJWTID();
        } catch (java.text.ParseException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /** A valid token for the given user. Roles are plain names such as {@code "ADMIN"}. */
    public static String token(long userId, String... roles) {
        return sign(TRUSTED_KEY, userId, JwtClaims.DEFAULT_ISSUER, Instant.now().plusSeconds(300), roles);
    }

    public static String expiredToken(long userId, String... roles) {
        return sign(TRUSTED_KEY, userId, JwtClaims.DEFAULT_ISSUER, Instant.now().minusSeconds(300), roles);
    }

    /** Correctly formed, but signed by a key the service does not trust. */
    public static String forgedToken(long userId, String... roles) {
        return sign(OTHER_KEY, userId, JwtClaims.DEFAULT_ISSUER, Instant.now().plusSeconds(300), roles);
    }

    public static String tokenFromAnotherIssuer(long userId, String... roles) {
        return sign(TRUSTED_KEY, userId, "someone-else", Instant.now().plusSeconds(300), roles);
    }

    private static String sign(RSAKey key, long userId, String issuer, Instant expiresAt, String... roles) {
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(issuer)
                    .subject(Long.toString(userId))
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(expiresAt.minusSeconds(600)))
                    .expirationTime(Date.from(expiresAt))
                    .claim(JwtClaims.ROLES, List.of(roles))
                    .claim(JwtClaims.KYC, "VERIFIED")
                    .claim(JwtClaims.ISSUED_AT_MILLIS, System.currentTimeMillis())
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RSAKey generateKey() {
        try {
            return new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
