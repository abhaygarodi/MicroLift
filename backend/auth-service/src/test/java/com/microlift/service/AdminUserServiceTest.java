package com.microlift.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.microlift.common.audit.AuditLog;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.security.CurrentUser;
import com.microlift.entity.User;
import com.microlift.repository.UserRepository;
import com.microlift.security.TokenDenylist;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AdminUserServiceTest {

    private static final CurrentUser ADMIN = new CurrentUser(1, Set.of("ADMIN"), "VERIFIED");

    @Mock
    private UserRepository users;

    @Mock
    private TokenDenylist denylist;

    @Mock
    private AuditLog audit;

    @InjectMocks
    private AdminUserService service;

    @Test
    void approvingKycMarksTheUserVerifiedAndIsRecorded() {
        User user = new User();
        user.setId(7L);
        when(users.findById(7L)).thenReturn(Optional.of(user));

        service.reviewKyc(ADMIN, 7L, "verified");

        assertThat(user.isVerified()).isTrue();
        assertThat(user.getKycStatus()).isEqualTo("VERIFIED");
        verify(audit).record(ADMIN, "USER_KYC_REVIEWED", "USER", 7L, "VERIFIED");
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
    void aKycFileNameCannotClimbOutOfTheUploadFolder() {
        assertThatThrownBy(() -> service.loadKycFile(ADMIN, "../pom.xml"))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.loadKycFile(ADMIN, "no-such-file.pdf"))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(audit);
    }
}
