package com.microlift.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.microlift.common.security.CurrentUser;
import com.microlift.entity.User;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

class TokenServiceTest {

    private final SecurityConfig config = new SecurityConfig();
    private final JwtKeys keys = JwtKeys.generate();
    private final JwtDecoder decoder = config.jwtDecoder(keys, "microlift-auth");

    @Test
    void anIssuedTokenIsAcceptedByTheMatchingDecoderAndDescribesTheUser() {
        TokenService.IssuedToken token = service(keys, Duration.ofMinutes(15)).issue(user(42L, User.Role.BENEFICIARY, "VERIFIED"));

        Jwt jwt = decoder.decode(token.value());
        CurrentUser caller = CurrentUser.from(jwt);

        assertThat(token.expiresInSeconds()).isEqualTo(900);
        assertThat(caller.id()).isEqualTo(42);
        assertThat(caller.roles()).containsExactly("BENEFICIARY");
        assertThat(caller.kycStatus()).isEqualTo("VERIFIED");
        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256").containsKey("kid");
        assertThat(ChronoUnit.SECONDS.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(900);
        assertThat(jwt.getClaims()).doesNotContainKeys("email", "name", "password");
        // The issue time in milliseconds lets the gateway tell this token from one cancelled a moment earlier.
        long issuedAtMillis = ((Number) jwt.getClaim("iat_ms")).longValue();
        assertThat(issuedAtMillis / 1000).isEqualTo(jwt.getIssuedAt().getEpochSecond());
    }

    @Test
    void aUserWithoutKycGetsAnExplicitNoneValue() {
        Jwt jwt = decoder.decode(service(keys, Duration.ofMinutes(15)).issue(user(7L, User.Role.DONOR, null)).value());

        assertThat(CurrentUser.from(jwt).kycStatus()).isEqualTo("NONE");
    }

    @Test
    void everyTokenHasItsOwnId() {
        TokenService service = service(keys, Duration.ofMinutes(15));
        User user = user(7L, User.Role.DONOR, null);

        assertThat(decoder.decode(service.issue(user).value()).getId())
                .isNotEqualTo(decoder.decode(service.issue(user).value()).getId());
    }

    @Test
    void tokensFromAnotherKeyOrAnotherIssuerAreRejected() {
        User admin = user(1L, User.Role.ADMIN, null);
        String fromAnotherKey = service(JwtKeys.generate(), Duration.ofMinutes(15)).issue(admin).value();
        String fromAnotherIssuer = new TokenService(config.jwtEncoder(keys), "someone-else", Duration.ofMinutes(15))
                .issue(admin).value();

        assertThatThrownBy(() -> decoder.decode(fromAnotherKey)).isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> decoder.decode(fromAnotherIssuer)).isInstanceOf(JwtValidationException.class);
    }

    @Test
    void aTokenCannotBeIssuedAlreadyExpired() {
        TokenService misconfigured = service(keys, Duration.ofMinutes(-5));

        assertThatThrownBy(() -> misconfigured.issue(user(1L, User.Role.ADMIN, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aKeySurvivesTheRoundTripThroughItsConfiguredForm() {
        JwtKeys restored = JwtKeys.fromBase64Pkcs8(keys.toBase64Pkcs8());

        assertThat(restored.publicKey()).isEqualTo(keys.publicKey());
        assertThat(restored.publicJwkSet()).isEqualTo(keys.publicJwkSet());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> published = (List<Map<String, Object>>) restored.publicJwkSet().get("keys");
        // "d", "p" and "q" are the private parts of an RSA key and must never be published.
        assertThat(published).singleElement().satisfies(key ->
                assertThat(key).containsKeys("kid", "n", "e").doesNotContainKeys("d", "p", "q", "dp", "dq", "qi"));
        assertThat(restored.toString()).startsWith("JwtKeys[kid=");
    }

    @Test
    void aKeyInTheOlderPkcs1LayoutThatOpenSslWritesIsAcceptedToo() {
        // A 2048-bit PKCS#8 RSA key is a 26-byte envelope followed by the PKCS#1 key itself.
        byte[] pkcs8 = Base64.getDecoder().decode(keys.toBase64Pkcs8());
        byte[] pkcs1 = Arrays.copyOfRange(pkcs8, 26, pkcs8.length);

        JwtKeys restored = JwtKeys.fromBase64Pkcs8(Base64.getEncoder().encodeToString(pkcs1));

        assertThat(restored.publicKey()).isEqualTo(keys.publicKey());
        String token = service(restored, Duration.ofMinutes(15)).issue(user(3L, User.Role.DONOR, null)).value();
        assertThat(decoder.decode(token).getSubject()).isEqualTo("3");
    }

    @Test
    void aMissingOrUnusableKeyStopsTheServiceWithoutEchoingIt() {
        assertThatThrownBy(() -> config.jwtKeys(" "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_PRIVATE_KEY");

        String notAKey = Base64.getEncoder().encodeToString("definitely-not-a-key".getBytes());
        assertThatThrownBy(() -> config.jwtKeys(notAKey))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining(notAKey)
                .hasNoCause();
    }

    private TokenService service(JwtKeys signingKeys, Duration lifetime) {
        return new TokenService(config.jwtEncoder(signingKeys), "microlift-auth", lifetime);
    }

    private static User user(Long id, User.Role role, String kycStatus) {
        User user = new User();
        user.setId(id);
        user.setEmail("person@example.com");
        user.setRole(role);
        user.setKycStatus(kycStatus);
        return user;
    }
}
