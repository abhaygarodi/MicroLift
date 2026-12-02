package com.microlift.security;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponseException;

/**
 * Slows down password guessing. Failed logins are counted per email address in Redis; after
 * too many inside the window, further attempts for that address are refused with 429 until
 * the window ends. A successful login clears the count.
 *
 * <p>The count is kept under a hash of the address, so Redis holds no email. If Redis
 * cannot be reached, logins are allowed: an outage must not lock every user out.
 */
@Component
public class LoginAttemptService {

    private static final String KEY = "microlift:login:failures:";
    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    private final StringRedisTemplate redis;
    private final int maxFailures;
    private final Duration window;

    public LoginAttemptService(StringRedisTemplate redis,
            @Value("${microlift.security.login.max-failures:5}") int maxFailures,
            @Value("${microlift.security.login.lock-window:15m}") Duration window) {
        this.redis = redis;
        this.maxFailures = maxFailures;
        this.window = window;
    }

    /** Refuses the attempt with 429 and a Retry-After header if the address is locked. */
    public void requireNotLocked(String email) {
        String key = key(email);
        try {
            String failures = redis.opsForValue().get(key);
            if (failures != null && Integer.parseInt(failures) >= maxFailures) {
                Long secondsLeft = redis.getExpire(key, TimeUnit.SECONDS);
                long retryAfter = secondsLeft == null || secondsLeft < 1 ? window.toSeconds() : secondsLeft;
                ErrorResponseException tooMany = new ErrorResponseException(HttpStatus.TOO_MANY_REQUESTS,
                        ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,
                                "Too many failed sign-in attempts. Try again later."), null);
                tooMany.getHeaders().set(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfter));
                throw tooMany;
            }
        } catch (DataAccessException | NumberFormatException e) {
            log.error("Could not read the login attempt count; allowing the attempt: {}", e.getMessage());
        }
    }

    public void recordFailure(String email) {
        String key = key(email);
        try {
            Long failures = redis.opsForValue().increment(key);
            if (failures != null && failures == 1) {
                redis.expire(key, window);
            }
        } catch (DataAccessException e) {
            log.error("Could not record a failed login: {}", e.getMessage());
        }
    }

    public void recordSuccess(String email) {
        try {
            redis.delete(key(email));
        } catch (DataAccessException e) {
            log.error("Could not clear the login attempt count: {}", e.getMessage());
        }
    }

    private static String key(String email) {
        String normalised = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        return KEY + RefreshTokenService.hash(normalised);
    }
}
