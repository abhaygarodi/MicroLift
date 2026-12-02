package com.microlift.security;

import com.microlift.entity.RefreshToken;
import com.microlift.repository.RefreshTokenRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues and rotates refresh tokens.
 *
 * <p>A refresh token is 256 random bits, handed to the client once and stored only as a
 * hash. Each use replaces it with a new token from the same family. If a token that was
 * already used turns up again later, someone has a stolen copy, so the whole family is
 * revoked and both parties must sign in again. A short grace period covers the honest case
 * of two browser tabs renewing at the same moment.
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final int TOKEN_BYTES = 32;

    private final RefreshTokenRepository repository;
    private final Duration lifetime;
    private final Duration reuseGrace;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public RefreshTokenService(RefreshTokenRepository repository,
            @Value("${microlift.security.refresh-token.ttl:14d}") Duration lifetime,
            @Value("${microlift.security.refresh-token.reuse-grace:20s}") Duration reuseGrace) {
        this(repository, lifetime, reuseGrace, Clock.systemUTC());
    }

    RefreshTokenService(RefreshTokenRepository repository, Duration lifetime, Duration reuseGrace, Clock clock) {
        this.repository = repository;
        this.lifetime = lifetime;
        this.reuseGrace = reuseGrace;
        this.clock = clock;
    }

    /** Starts a new family for a fresh login and returns the token to hand to the client. */
    @Transactional
    public String issue(Long userId) {
        return store(userId, UUID.randomUUID().toString());
    }

    /**
     * Exchanges a refresh token for its successor.
     *
     * @throws InvalidRefreshTokenException if the token cannot be used; a detected reuse has
     *         then also revoked the family, which is why this exception does not roll back
     */
    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public Rotation rotate(String presentedToken) {
        Instant now = clock.instant();
        RefreshToken token = repository.findByTokenHashForUpdate(hash(presentedToken))
                .orElseThrow(() -> new InvalidRefreshTokenException("The refresh token is not valid"));
        if (token.getRevokedAt() != null || !token.getExpiresAt().isAfter(now)) {
            throw new InvalidRefreshTokenException("The refresh token is not valid");
        }
        if (token.getUsedAt() == null) {
            token.setUsedAt(now);
        } else if (token.getUsedAt().plus(reuseGrace).isBefore(now)) {
            int revoked = repository.revokeFamily(token.getFamilyId(), now);
            log.warn("Refresh token reuse detected for user {}; revoked {} token(s) of the family",
                    token.getUserId(), revoked);
            throw new InvalidRefreshTokenException("The refresh token is not valid");
        }
        return new Rotation(token.getUserId(), store(token.getUserId(), token.getFamilyId()));
    }

    /** Ends the session a refresh token belongs to. Unknown tokens are ignored. */
    @Transactional
    public void revokeFamilyOf(String presentedToken) {
        repository.findByTokenHashForUpdate(hash(presentedToken))
                .ifPresent(token -> repository.revokeFamily(token.getFamilyId(), clock.instant()));
    }

    /** Ends every session of a user, for example after a password change. */
    @Transactional
    public void revokeAllFor(Long userId) {
        repository.revokeAllForUser(userId, clock.instant());
    }

    public long lifetimeSeconds() {
        return lifetime.toSeconds();
    }

    /** Old rows are of no use once expired; keep a day of history for investigations. */
    @Scheduled(cron = "${microlift.security.refresh-token.cleanup-cron:0 30 3 * * *}")
    @Transactional
    public void deleteExpired() {
        int deleted = repository.deleteExpiredBefore(clock.instant().minus(Duration.ofDays(1)));
        if (deleted > 0) {
            log.info("Deleted {} expired refresh token(s)", deleted);
        }
    }

    private String store(Long userId, String familyId) {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = clock.instant();
        repository.save(new RefreshToken(userId, hash(token), familyId, now, now.plus(lifetime)));
        return token;
    }

    static String hash(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The user a refresh token belonged to and the token that replaces it. */
    public record Rotation(Long userId, String newRefreshToken) {
    }
}
