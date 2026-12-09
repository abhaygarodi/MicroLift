package com.microlift.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.microlift.common.audit.AuditLog;
import com.microlift.common.error.ConflictException;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.security.CurrentUser;
import com.microlift.entity.User;
import com.microlift.entity.UserToken;
import com.microlift.mail.AccountMail;
import com.microlift.repository.UserRepository;
import com.microlift.security.OneTimeTokenService;
import com.microlift.security.TokenDenylist;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AdminUserServiceTest {

    private static final CurrentUser ADMIN = new CurrentUser(1, Set.of("ADMIN"), "VERIFIED");

    @Mock
    private UserRepository users;

    @Mock
    private TokenDenylist denylist;

    @Mock
    private AuditLog audit;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private OneTimeTokenService oneTimeTokens;

    @Mock
    private ApplicationEventPublisher events;

    @InjectMocks
    private AdminUserService service;

    @Test
    void approvingKycMarksTheUserVerifiedAndIsRecorded() {
        User user = new User();
        user.setId(7L);
        user.setKycDocumentUrl("https://api.microlift.example/api/v1/media/documents/0b0e7a52-6f0c-4c53-9a4e-2f6f8f2f1a11");
        when(users.findById(7L)).thenReturn(Optional.of(user));

        service.reviewKyc(ADMIN, 7L, "verified");

        assertThat(user.isVerified()).isTrue();
        assertThat(user.getKycStatus()).isEqualTo("VERIFIED");
        verify(audit).record(ADMIN, "USER_KYC_REVIEWED", "USER", 7L, "VERIFIED");
    }

    @Test
    void anAccountThatSubmittedNoDocumentCannotBeVerified() {
        User user = new User();
        user.setId(7L);
        when(users.findById(7L)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.reviewKyc(ADMIN, 7L, "VERIFIED")).isInstanceOf(ConflictException.class);

        assertThat(user.isVerified()).isFalse();
        assertThat(user.getKycStatus()).isNull();
        verifyNoInteractions(audit);
    }

    @Test
    void rejectingKycLeavesTheUserUnverified() {
        User user = new User();
        user.setId(7L);
        user.setVerified(true);
        when(users.findById(7L)).thenReturn(Optional.of(user));

        service.reviewKyc(ADMIN, 7L, "REJECTED");

        assertThat(user.isVerified()).isFalse();
        verify(audit).record(ADMIN, "USER_KYC_REVIEWED", "USER", 7L, "REJECTED");
    }

    @Test
    void anUnknownStatusIsRefusedBeforeAnythingChanges() {
        assertThatThrownBy(() -> service.reviewKyc(ADMIN, 7L, "APPROVED-BY-ME"))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(users, audit);
    }

    @Test
    void deletingAnAccountCancelsItsTokensAndIsRecorded() {
        when(users.existsById(9L)).thenReturn(true);

        service.deleteUser(ADMIN, 9L);

        verify(users).deleteById(9L);
        verify(denylist).revokeAllFor(9L);
        verify(audit).record(ADMIN, "USER_DELETED", "USER", 9L, null);
    }

    @Test
    void deletingAMissingAccountIsNotFoundAndNotRecorded() {
        when(users.existsById(9L)).thenReturn(false);

        assertThatThrownBy(() -> service.deleteUser(ADMIN, 9L)).isInstanceOf(ResourceNotFoundException.class);

        verify(users, never()).deleteById(any());
        verifyNoInteractions(audit, denylist);
    }

    @Test
    void invitingAnAdministratorCreatesTheAccountWithAPasswordNobodyKnowsAndEmailsALink() {
        when(users.existsByEmail("new.admin@example.com")).thenReturn(false);
        when(passwordEncoder.encode(any())).thenReturn("hash-of-a-random-value");
        when(users.save(any(User.class))).thenAnswer(call -> {
            User saved = call.getArgument(0);
            saved.setId(31L);
            return saved;
        });
        when(oneTimeTokens.issue(31L, UserToken.Purpose.PASSWORD_RESET, AdminUserService.ADMIN_INVITE_LIFETIME))
                .thenReturn("one-time-token");

        service.inviteAdministrator(ADMIN, " New Admin ", " new.admin@example.com ");

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getRole()).isEqualTo(User.Role.ADMIN);
        assertThat(saved.getValue().getEmail()).isEqualTo("new.admin@example.com");
        assertThat(saved.getValue().getFullName()).isEqualTo("New Admin");
        assertThat(saved.getValue().getPassword()).isEqualTo("hash-of-a-random-value");
        ArgumentCaptor<CharSequence> throwaway = ArgumentCaptor.forClass(CharSequence.class);
        verify(passwordEncoder).encode(throwaway.capture());
        // 256 random bits, and within the 72 bytes BCrypt accepts.
        assertThat(throwaway.getValue().length()).isBetween(43, 72);
        verify(events).publishEvent(
                new AccountMail(AccountMail.Kind.ADMIN_INVITE, "new.admin@example.com", "New Admin", "one-time-token"));
        verify(audit).record(ADMIN, "ADMIN_INVITED", "USER", 31L, null);
    }

    @Test
    void anExistingAccountIsNeverTurnedIntoAnAdministratorByAnInvitation() {
        when(users.existsByEmail("donor@example.com")).thenReturn(true);

        assertThatThrownBy(() -> service.inviteAdministrator(ADMIN, "Donor", "donor@example.com"))
                .isInstanceOf(ConflictException.class);

        verify(users, never()).save(any());
        verifyNoInteractions(audit, events, oneTimeTokens);
    }
}
