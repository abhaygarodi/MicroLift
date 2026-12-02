package com.microlift.security;

import com.microlift.entity.UserToken;
import com.microlift.repository.UserTokenRepository;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues and redeems the single-use tokens that go out in emails: confirm your address,
 * reset your password. A token is 256 random bits, stored only as a hash, and works once.
 * Issuing a new one cancels the user's earlier ones of the same kind, so only the latest
 * email is live.
 */
@Service
public class OneTimeTokenService {

    private static final int TOKEN_BYTES = 32;

    private final UserTokenRepository repository;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public OneTimeTokenService(UserTokenRepository repository) {
        this(repository, Clock.systemUTC());
    }

    OneTimeTokenService(UserTokenRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** Creates a token for the user and returns the value to put in the email. */
    @Transactional
    public String issue(Long userId, UserToken.Purpose purpose, Duration lifetime) {
        Instant now = clock.instant();
        repository.invalidateOpen(userId, purpose, now);
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        repository.save(new UserToken(userId, purpose, RefreshTokenService.hash(token), now, now.plus(lifetime)));
        return token;
    }

    /**
     * Uses up a token and returns the user it was issued to.
     *
     * @throws InvalidLinkException if it is unknown, of another kind, already used or expired
     */
    @Transactional
    public Long redeem(String presentedToken, UserToken.Purpose purpose) {
        Instant now = clock.instant();
        UserToken token = repository.findByTokenHashForUpdate(RefreshTokenService.hash(presentedToken))
                .filter(found -> found.getPurpose() == purpose)
                .filter(found -> found.getUsedAt() == null)
                .filter(found -> found.getExpiresAt().isAfter(now))
                .orElseThrow(InvalidLinkException::new);
        token.setUsedAt(now);
        return token.getUserId();
    }

    /** How many tokens of this kind the user was sent in the given period, to limit email floods. */
    @Transactional(readOnly = true)
    public long issuedSince(Long userId, UserToken.Purpose purpose, Duration period) {
        return repository.countByUserIdAndPurposeAndCreatedAtAfter(userId, purpose, clock.instant().minus(period));
    }

    @Scheduled(cron = "${microlift.security.one-time-token.cleanup-cron:0 40 3 * * *}")
    @Transactional
    public void deleteExpired() {
        repository.deleteExpiredBefore(clock.instant().minus(Duration.ofDays(1)));
    }
}
