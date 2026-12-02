package com.microlift.service;

import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.security.CurrentUser;
import com.microlift.entity.User;
import com.microlift.entity.UserToken;
import com.microlift.mail.AccountMail;
import com.microlift.repository.UserRepository;
import com.microlift.security.LoginAttemptService;
import com.microlift.security.OneTimeTokenService;
import com.microlift.security.RefreshTokenService;
import com.microlift.security.TokenDenylist;
import java.time.Duration;
import java.time.Instant;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Proving an email address and recovering or changing a password. Every step that sends an
 * email does so with a single-use token and gives the caller no hint about whether an
 * address has an account.
 */
@Service
@Transactional
public class AccountService {

    static final Duration VERIFICATION_LINK_LIFETIME = Duration.ofHours(24);
    static final Duration RESET_LINK_LIFETIME = Duration.ofMinutes(30);
    /** More requests than this in an hour are ignored, so nobody can flood an inbox. */
    static final int MAX_EMAILS_PER_HOUR = 3;

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final OneTimeTokenService oneTimeTokens;
    private final RefreshTokenService refreshTokens;
    private final TokenDenylist denylist;
    private final LoginAttemptService loginAttempts;
    private final ApplicationEventPublisher events;

    public AccountService(UserRepository users, PasswordEncoder passwordEncoder, OneTimeTokenService oneTimeTokens,
            RefreshTokenService refreshTokens, TokenDenylist denylist, LoginAttemptService loginAttempts,
            ApplicationEventPublisher events) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.oneTimeTokens = oneTimeTokens;
        this.refreshTokens = refreshTokens;
        this.denylist = denylist;
        this.loginAttempts = loginAttempts;
        this.events = events;
    }

    /** Emails a confirmation link, unless the address is confirmed already or was sent several just now. */
    public void sendVerification(User user) {
        if (user.getEmailVerifiedAt() != null || tooManyRecently(user, UserToken.Purpose.EMAIL_VERIFICATION)) {
            return;
        }
        String token = oneTimeTokens.issue(user.getId(), UserToken.Purpose.EMAIL_VERIFICATION, VERIFICATION_LINK_LIFETIME);
        events.publishEvent(new AccountMail(AccountMail.Kind.VERIFY_EMAIL, user.getEmail(), user.getFullName(), token));
    }

    public void resendVerification(CurrentUser caller) {
        sendVerification(users.findById(caller.id()).orElseThrow(() -> new ResourceNotFoundException("User not found")));
    }

    public void verifyEmail(String token) {
        Long userId = oneTimeTokens.redeem(token, UserToken.Purpose.EMAIL_VERIFICATION);
        users.findById(userId).ifPresent(user -> {
            if (user.getEmailVerifiedAt() == null) {
                user.setEmailVerifiedAt(Instant.now());
            }
        });
    }

    /** Always succeeds from the caller's point of view, whether or not the address has an account. */
    public void forgotPassword(String email) {
        users.findByEmail(email == null ? "" : email.trim()).ifPresent(user -> {
            if (tooManyRecently(user, UserToken.Purpose.PASSWORD_RESET)) {
                return;
            }
            String token = oneTimeTokens.issue(user.getId(), UserToken.Purpose.PASSWORD_RESET, RESET_LINK_LIFETIME);
            events.publishEvent(new AccountMail(AccountMail.Kind.RESET_PASSWORD, user.getEmail(), user.getFullName(), token));
        });
    }

    public void resetPassword(String token, String newPassword) {
        Long userId = oneTimeTokens.redeem(token, UserToken.Purpose.PASSWORD_RESET);
        User user = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        // Whoever opened the link controls the mailbox, which also proves the address.
        if (user.getEmailVerifiedAt() == null) {
            user.setEmailVerifiedAt(Instant.now());
        }
        setPasswordAndSignOutEverywhere(user, newPassword);
        loginAttempts.recordSuccess(user.getEmail());
    }

    public void changePassword(CurrentUser caller, String currentPassword, String newPassword) {
        User user = users.findById(caller.id()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new BadCredentialsException("The current password is not correct");
        }
        setPasswordAndSignOutEverywhere(user, newPassword);
    }

    /**
     * A new password ends every session: anyone who was signed in with the old one, on any
     * device, has to sign in again.
     */
    private void setPasswordAndSignOutEverywhere(User user, String newPassword) {
        user.setPassword(passwordEncoder.encode(newPassword));
        refreshTokens.revokeAllFor(user.getId());
        denylist.revokeAllFor(user.getId());
        events.publishEvent(new AccountMail(AccountMail.Kind.PASSWORD_CHANGED, user.getEmail(), user.getFullName(), null));
    }

    private boolean tooManyRecently(User user, UserToken.Purpose purpose) {
        return oneTimeTokens.issuedSince(user.getId(), purpose, Duration.ofHours(1)) >= MAX_EMAILS_PER_HOUR;
    }
}
