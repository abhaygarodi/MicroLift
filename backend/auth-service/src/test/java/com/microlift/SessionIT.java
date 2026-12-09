package com.microlift;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.entity.User;
import com.microlift.repository.RefreshTokenRepository;
import com.microlift.support.IntegrationTestBase;
import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Sessions over HTTP against real MySQL and Redis: renewing, signing out and throttling. */
class SessionIT extends IntegrationTestBase {

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private RefreshTokenRepository refreshTokens;

    @Test
    void aRefreshTokenRenewsTheSessionAndIsReplacedEachTime() {
        User donor = user(User.Role.DONOR);
        Map<String, Object> login = login(donor.getEmail(), PASSWORD).getBody();
        assertThat(login).containsKeys("token", "refreshToken", "expiresIn", "refreshExpiresIn");

        ResponseEntity<Map<String, Object>> renewed = refresh((String) login.get("refreshToken"));

        assertThat(renewed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(renewed.getBody().get("refreshToken")).isNotEqualTo(login.get("refreshToken"));
        assertThat(renewed.getBody()).containsEntry("email", donor.getEmail()).containsEntry("role", "DONOR");
        String newAccessToken = (String) renewed.getBody().get("token");
        assertThat(get("/api/v1/auth/users/" + donor.getId(), newAccessToken).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(refresh((String) renewed.getBody().get("refreshToken")).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void theRefreshTokenIsNotStoredInTheDatabase() {
        User donor = user(User.Role.DONOR);
        String refreshToken = (String) login(donor.getEmail(), PASSWORD).getBody().get("refreshToken");

        assertThat(refreshTokens.findAll())
                .filteredOn(stored -> stored.getUserId().equals(donor.getId()))
                .singleElement()
                .satisfies(stored -> assertThat(stored.getTokenHash()).hasSize(64).isNotEqualTo(refreshToken));
    }

    @Test
    void aMadeUpOrMissingRefreshTokenIsRefused() {
        assertThat(refresh("this-was-never-issued").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(post("/api/v1/auth/refresh", Map.of("refreshToken", ""), null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/v1/auth/refresh", Map.of(), null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void signingOutEndsTheSessionAndCancelsTheAccessToken() throws ParseException {
        User donor = user(User.Role.DONOR);
        Map<String, Object> login = login(donor.getEmail(), PASSWORD).getBody();
        String accessToken = (String) login.get("token");
        String refreshToken = (String) login.get("refreshToken");
        Map<String, Object> otherDevice = login(donor.getEmail(), PASSWORD).getBody();

        ResponseEntity<Map<String, Object>> logout =
                post("/api/v1/auth/logout", Map.of("refreshToken", refreshToken), accessToken);

        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(refresh(refreshToken).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        // The gateway reads this entry and refuses the access token from now on.
        String tokenId = SignedJWT.parse(accessToken).getJWTClaimsSet().getJWTID();
        assertThat(redis.hasKey("microlift:denylist:jti:" + tokenId)).isTrue();
        assertThat(redis.getExpire("microlift:denylist:jti:" + tokenId)).isPositive();
        // Signing out on one device leaves the other signed in.
        assertThat(refresh((String) otherDevice.get("refreshToken")).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void signingOutNeedsAnAccessTokenAndWorksWithoutARefreshToken() {
        User donor = user(User.Role.DONOR);
        String accessToken = (String) login(donor.getEmail(), PASSWORD).getBody().get("token");

        assertThat(post("/api/v1/auth/logout", null, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(post("/api/v1/auth/logout", null, accessToken).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void deletingAnAccountEndsItsSessionsAndCancelsItsAccessTokens() {
        User beneficiary = user(User.Role.BENEFICIARY);
        String refreshToken = (String) login(beneficiary.getEmail(), PASSWORD).getBody().get("refreshToken");

        assertThat(delete("/api/v1/admin/users/" + beneficiary.getId(), tokenFor(user(User.Role.ADMIN))).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        assertThat(refresh(refreshToken).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(redis.hasKey("microlift:denylist:user:" + beneficiary.getId())).isTrue();
    }

    @Test
    void repeatedWrongPasswordsLockTheAddressOutEvenForTheRightPassword() {
        User donor = user(User.Role.DONOR);
        User bystander = user(User.Role.DONOR);

        for (int attempt = 1; attempt <= 5; attempt++) {
            assertThat(login(donor.getEmail(), "wrong-" + attempt).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
        ResponseEntity<Map<String, Object>> locked = login(donor.getEmail(), PASSWORD);

        assertThat(locked.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(Long.parseLong(locked.getHeaders().getFirst("Retry-After"))).isBetween(1L, 900L);
        assertThat(locked.getBody()).containsEntry("status", 429);
        // Other accounts are not affected, and Redis holds no email address.
        assertThat(login(bystander.getEmail(), PASSWORD).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(redis.keys("microlift:login:failures:*")).isNotEmpty()
                .allSatisfy(key -> assertThat(key).doesNotContain("@"));
    }

    @Test
    void aSuccessfulSignInClearsEarlierFailures() {
        User donor = user(User.Role.DONOR);

        for (int round = 0; round < 3; round++) {
            for (int attempt = 0; attempt < 4; attempt++) {
                assertThat(login(donor.getEmail(), "wrong").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            }
            assertThat(login(donor.getEmail(), PASSWORD).getStatusCode()).isEqualTo(HttpStatus.OK);
        }
    }

    private ResponseEntity<Map<String, Object>> login(String email, String password) {
        return post("/api/v1/auth/login", Map.of("email", email, "password", password), null);
    }

    private ResponseEntity<Map<String, Object>> refresh(String refreshToken) {
        return post("/api/v1/auth/refresh", Map.of("refreshToken", refreshToken), null);
    }
}
