package com.microlift.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.microlift.entity.RefreshToken;
import com.microlift.repository.RefreshTokenRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RefreshTokenServiceTest {

    private static final Duration LIFETIME = Duration.ofDays(14);
    private static final Duration GRACE = Duration.ofSeconds(20);

    /** Stored tokens by hash: a stand-in for the table. */
    private final Map<String, RefreshToken> table = new LinkedHashMap<>();
    private final MovableClock clock = new MovableClock(Instant.parse("2026-12-01T10:00:00Z"));
    private RefreshTokenService service;

    @BeforeEach
    void setUp() {
        RefreshTokenRepository repository = mock(RefreshTokenRepository.class);
        when(repository.save(any(RefreshToken.class))).thenAnswer(call -> {
            RefreshToken token = call.getArgument(0);
            table.put(token.getTokenHash(), token);
            return token;
        });
        when(repository.findByTokenHashForUpdate(anyString()))
                .thenAnswer(call -> Optional.ofNullable(table.get(call.<String>getArgument(0))));
        when(repository.revokeFamily(anyString(), any(Instant.class))).thenAnswer(call -> {
            String family = call.getArgument(0);
            Instant now = call.getArgument(1);
            return (int) table.values().stream()
                    .filter(token -> token.getFamilyId().equals(family) && token.getRevokedAt() == null)
                    .peek(token -> token.setRevokedAt(now)).count();
        });
        when(repository.revokeAllForUser(any(Long.class), any(Instant.class))).thenAnswer(call -> {
            Long userId = call.getArgument(0);
            Instant now = call.getArgument(1);
            return (int) table.values().stream()
                    .filter(token -> token.getUserId().equals(userId) && token.getRevokedAt() == null)
                    .peek(token -> token.setRevokedAt(now)).count();
        });
        service = new RefreshTokenService(repository, LIFETIME, GRACE, clock);
    }

    @Test
    void aTokenIsLongRandomAndStoredOnlyAsAHash() {
        String first = service.issue(7L);
        String second = service.issue(7L);

        assertThat(first).hasSizeGreaterThanOrEqualTo(43).isNotEqualTo(second);
        assertThat(table).hasSize(2).doesNotContainKey(first);
        assertThat(table.values()).allSatisfy(stored -> {
            assertThat(stored.getTokenHash()).hasSize(64).isNotEqualTo(first);
            assertThat(stored.getUserId()).isEqualTo(7L);
            assertThat(stored.getExpiresAt()).isEqualTo(clock.instant().plus(LIFETIME));
        });
        assertThat(table.values()).extracting(RefreshToken::getFamilyId).doesNotHaveDuplicates();
    }

    @Test
    void usingATokenReplacesItWithOneFromTheSameFamily() {
        String first = service.issue(7L);

        RefreshTokenService.Rotation rotation = service.rotate(first);

        assertThat(rotation.userId()).isEqualTo(7L);
        assertThat(rotation.newRefreshToken()).isNotEqualTo(first);
        assertThat(stored(first).getUsedAt()).isEqualTo(clock.instant());
        assertThat(stored(rotation.newRefreshToken()).getFamilyId()).isEqualTo(stored(first).getFamilyId());
        assertThat(stored(rotation.newRefreshToken()).getUsedAt()).isNull();
    }

    @Test
    void theSameTokenArrivingTwiceWithinTheGracePeriodIsAnHonestRace() {
        String first = service.issue(7L);
        service.rotate(first);
        clock.advance(GRACE.minusSeconds(1));

        RefreshTokenService.Rotation second = service.rotate(first);

        assertThat(second.newRefreshToken()).isNotBlank();
        assertThat(table.values()).allSatisfy(token -> assertThat(token.getRevokedAt()).isNull());
    }

    @Test
    void anAlreadyUsedTokenTurningUpLaterRevokesTheWholeSession() {
        String first = service.issue(7L);
        String second = service.rotate(first).newRefreshToken();
        String third = service.rotate(second).newRefreshToken();
        String otherSession = service.issue(7L);
        clock.advance(GRACE.plusSeconds(1));

        assertThatThrownBy(() -> service.rotate(first)).isInstanceOf(InvalidRefreshTokenException.class);

        // The newest token of that session is dead too: thief and owner must both sign in again.
        assertThatThrownBy(() -> service.rotate(third)).isInstanceOf(InvalidRefreshTokenException.class);
        assertThat(stored(first).getRevokedAt()).isNotNull();
        assertThat(stored(third).getRevokedAt()).isNotNull();
        // A separate login of the same user is not affected.
        assertThat(service.rotate(otherSession).userId()).isEqualTo(7L);
    }

    @Test
    void anExpiredOrUnknownTokenIsRefused() {
        String token = service.issue(7L);
        clock.advance(LIFETIME);

        assertThatThrownBy(() -> service.rotate(token)).isInstanceOf(InvalidRefreshTokenException.class);
        assertThatThrownBy(() -> service.rotate("never-issued")).isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void logoutEndsOneSessionAndAPasswordChangeEndsAll() {
        String laptop = service.issue(7L);
        String phone = service.issue(7L);
        String someoneElse = service.issue(8L);

        service.revokeFamilyOf(laptop);
        assertThatThrownBy(() -> service.rotate(laptop)).isInstanceOf(InvalidRefreshTokenException.class);
        assertThat(service.rotate(phone).userId()).isEqualTo(7L);

        service.revokeAllFor(7L);
        assertThat(table.values()).filteredOn(token -> token.getUserId().equals(7L))
                .allSatisfy(token -> assertThat(token.getRevokedAt()).isNotNull());
        assertThat(service.rotate(someoneElse).userId()).isEqualTo(8L);
    }

    @Test
    void revokingAnUnknownTokenDoesNothing() {
        service.revokeFamilyOf("never-issued");

        assertThat(table).isEmpty();
    }

    private RefreshToken stored(String token) {
        return table.get(RefreshTokenService.hash(token));
    }

    /** A clock the test moves by hand. */
    private static final class MovableClock extends Clock {

        private Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
