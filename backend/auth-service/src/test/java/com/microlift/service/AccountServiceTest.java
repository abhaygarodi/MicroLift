package com.microlift.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.microlift.common.security.CurrentUser;
import com.microlift.entity.User;
import com.microlift.entity.UserToken;
import com.microlift.mail.AccountMail;
import com.microlift.repository.UserRepository;
import com.microlift.security.InvalidLinkException;
import com.microlift.security.LoginAttemptService;
import com.microlift.security.OneTimeTokenService;
import com.microlift.security.RefreshTokenService;
import com.microlift.security.TokenDenylist;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock
    private UserRepository users;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private OneTimeTokenService oneTimeTokens;

    @Mock
    private RefreshTokenService refreshTokens;

    @Mock
    private TokenDenylist denylist;

    @Mock
    private LoginAttemptService loginAttempts;

    @Mock
    private ApplicationEventPublisher events;

    @InjectMocks
    private AccountService service;

    @Test
    void aNewUserIsEmailedAConfirmationLinkThatLastsADay() {
        User user = user(5L);
        when(oneTimeTokens.issue(5L, UserToken.Purpose.EMAIL_VERIFICATION, Duration.ofHours(24))).thenReturn("link-token");

        service.sendVerification(user);

        AccountMail mail = sentMails().get(0);
        assertThat(mail.kind()).isEqualTo(AccountMail.Kind.VERIFY_EMAIL);
        assertThat(mail.toAddress()).isEqualTo("dana@example.com");
        assertThat(mail.token()).isEqualTo("link-token");
        assertThat(mail.toString()).doesNotContain("link-token").doesNotContain("dana@example.com");
    }

    @Test
    void noConfirmationEmailGoesToAnAddressThatIsConfirmedOrWasJustSentSeveral() {
        User confirmed = user(5L);
        confirmed.setEmailVerifiedAt(Instant.now());
        User flooded = user(6L);
        when(oneTimeTokens.issuedSince(6L, UserToken.Purpose.EMAIL_VERIFICATION, Duration.ofHours(1))).thenReturn(3L);

        service.sendVerification(confirmed);
        service.sendVerification(flooded);

        verify(oneTimeTokens, never()).issue(any(), any(), any());
        verifyNoInteractions(events);
    }

    @Test
    void openingTheLinkConfirmsTheAddressOnce() {
        User user = user(5L);
        when(oneTimeTokens.redeem("link-token", UserToken.Purpose.EMAIL_VERIFICATION)).thenReturn(5L);
        when(users.findById(5L)).thenReturn(Optional.of(user));

        service.verifyEmail("link-token");

        assertThat(user.getEmailVerifiedAt()).isNotNull();
    }

    @Test
    void aBadLinkConfirmsNothing() {
        when(oneTimeTokens.redeem("bad", UserToken.Purpose.EMAIL_VERIFICATION)).thenThrow(new InvalidLinkException());

        assertThatThrownBy(() -> service.verifyEmail("bad")).isInstanceOf(InvalidLinkException.class);

        verifyNoInteractions(users);
    }

    @Test
    void askingToResetAnUnknownAddressDoesNothingAndSaysNothing() {
        when(users.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        service.forgotPassword(" nobody@example.com ");

        verifyNoInteractions(oneTimeTokens, events);
    }

    @Test
    void aKnownAddressIsEmailedAResetLinkThatLastsHalfAnHour() {
        when(users.findByEmail("dana@example.com")).thenReturn(Optional.of(user(5L)));
        when(oneTimeTokens.issue(5L, UserToken.Purpose.PASSWORD_RESET, Duration.ofMinutes(30))).thenReturn("reset-token");

        service.forgotPassword("dana@example.com");

        assertThat(sentMails()).singleElement().satisfies(mail -> {
            assertThat(mail.kind()).isEqualTo(AccountMail.Kind.RESET_PASSWORD);
            assertThat(mail.token()).isEqualTo("reset-token");
        });
    }

    @Test
    void resetRequestsBeyondTheHourlyLimitAreIgnored() {
        when(users.findByEmail("dana@example.com")).thenReturn(Optional.of(user(5L)));
        when(oneTimeTokens.issuedSince(5L, UserToken.Purpose.PASSWORD_RESET, Duration.ofHours(1))).thenReturn(3L);

        service.forgotPassword("dana@example.com");

        verify(oneTimeTokens, never()).issue(any(), any(), any());
        verifyNoInteractions(events);
    }

    @Test
    void resettingThePasswordSignsOutEveryDeviceClearsTheLockoutAndTellsTheUser() {
        User user = user(5L);
        user.setPassword("old-hash");
        when(oneTimeTokens.redeem("reset-token", UserToken.Purpose.PASSWORD_RESET)).thenReturn(5L);
        when(users.findById(5L)).thenReturn(Optional.of(user));
        when(passwordEncoder.encode("New-password-1")).thenReturn("new-hash");

        service.resetPassword("reset-token", "New-password-1");

        assertThat(user.getPassword()).isEqualTo("new-hash");
        assertThat(user.getEmailVerifiedAt()).isNotNull();
        verify(refreshTokens).revokeAllFor(5L);
        verify(denylist).revokeAllFor(5L);
        verify(loginAttempts).recordSuccess("dana@example.com");
        assertThat(sentMails()).singleElement().satisfies(mail -> {
            assertThat(mail.kind()).isEqualTo(AccountMail.Kind.PASSWORD_CHANGED);
            assertThat(mail.token()).isNull();
        });
    }

    @Test
    void changingThePasswordNeedsTheCurrentOne() {
        User user = user(5L);
        user.setPassword("old-hash");
        when(users.findById(5L)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("right", "old-hash")).thenReturn(true);
        when(passwordEncoder.encode("New-password-1")).thenReturn("new-hash");
        CurrentUser dana = new CurrentUser(5, Set.of("DONOR"), "NONE");

        service.changePassword(dana, "right", "New-password-1");

        assertThat(user.getPassword()).isEqualTo("new-hash");
        verify(refreshTokens).revokeAllFor(5L);
        verify(denylist).revokeAllFor(5L);

        assertThatThrownBy(() -> service.changePassword(dana, "wrong", "Another-password-2"))
                .isInstanceOf(BadCredentialsException.class);
        assertThat(user.getPassword()).isEqualTo("new-hash");
        verify(passwordEncoder, never()).encode(eq("Another-password-2"));
    }

    private List<AccountMail> sentMails() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(captor.capture());
        return captor.getAllValues().stream().map(AccountMail.class::cast).toList();
    }

    private static User user(Long id) {
        User user = new User();
        user.setId(id);
        user.setEmail("dana@example.com");
        user.setFullName("Dana");
        user.setRole(User.Role.DONOR);
        return user;
    }
}
