package com.microlift.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.microlift.common.error.ConflictException;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.security.CurrentUser;
import com.microlift.dto.AuthResponse;
import com.microlift.dto.LoginRequest;
import com.microlift.dto.RegisterRequest;
import com.microlift.dto.UserResponse;
import com.microlift.entity.User;
import com.microlift.repository.UserRepository;
import com.microlift.security.InvalidRefreshTokenException;
import com.microlift.security.LoginAttemptService;
import com.microlift.security.RefreshTokenService;
import com.microlift.security.TokenDenylist;
import com.microlift.security.TokenService;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    private static final CurrentUser ADMIN = new CurrentUser(1, Set.of("ADMIN"), "VERIFIED");

    @Mock
    private UserRepository repository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private TokenService tokenService;

    @Mock
    private RefreshTokenService refreshTokens;

    @Mock
    private TokenDenylist denylist;

    @Mock
    private LoginAttemptService loginAttempts;

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        lenient().when(passwordEncoder.encode(anyString())).thenReturn("encoded-value");
        lenient().when(tokenService.issue(any())).thenReturn(new TokenService.IssuedToken("token", 900));
        lenient().when(refreshTokens.issue(any())).thenReturn("refresh-token");
        lenient().when(refreshTokens.lifetimeSeconds()).thenReturn(1_209_600L);
        lenient().when(repository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        authService = new AuthServiceImpl(repository, passwordEncoder, tokenService, refreshTokens, denylist,
                loginAttempts);
    }

    @Test
    void signingInStartsASessionAndCountsFailuresPerAddress() {
        User stored = user(5L, "dana@example.com", User.Role.DONOR);
        stored.setPassword("stored-hash");
        when(repository.findByEmail("dana@example.com")).thenReturn(Optional.of(stored));
        when(passwordEncoder.matches("right", "stored-hash")).thenReturn(true);

        AuthResponse response = authService.authenticate(new LoginRequest("dana@example.com", "right"));

        assertThat(response.getRefreshToken()).isEqualTo("refresh-token");
        assertThat(response.getRefreshExpiresIn()).isEqualTo(1_209_600L);
        verify(loginAttempts).recordSuccess("dana@example.com");
        verify(refreshTokens).issue(5L);

        assertThatThrownBy(() -> authService.authenticate(new LoginRequest("dana@example.com", "wrong")))
                .isInstanceOf(BadCredentialsException.class);
        verify(loginAttempts).recordFailure("dana@example.com");
        verify(loginAttempts, times(2)).requireNotLocked("dana@example.com");
    }

    @Test
    void renewingASessionIssuesANewPairForTheSameUser() {
        User stored = user(5L, "dana@example.com", User.Role.DONOR);
        when(refreshTokens.rotate("old")).thenReturn(new RefreshTokenService.Rotation(5L, "new"));
        when(repository.findById(5L)).thenReturn(Optional.of(stored));

        AuthResponse response = authService.refresh("old");

        assertThat(response.getToken()).isEqualTo("token");
        assertThat(response.getRefreshToken()).isEqualTo("new");
        assertThat(response.getId()).isEqualTo(5L);
    }

    @Test
    void aSessionOfADeletedAccountCannotBeRenewed() {
        when(refreshTokens.rotate("old")).thenReturn(new RefreshTokenService.Rotation(5L, "new"));
        when(repository.findById(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.refresh("old")).isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void signingOutCancelsTheAccessTokenAndTheSession() {
        Instant expiresAt = Instant.parse("2026-12-01T10:15:00Z");

        authService.logout("token-id", expiresAt, "refresh-token");
        authService.logout("other-id", expiresAt, null);

        verify(denylist).revoke("token-id", expiresAt);
        verify(denylist).revoke("other-id", expiresAt);
        verify(refreshTokens).revokeFamilyOf("refresh-token");
    }

    @Test
    void deletingAnAccountCancelsItsAccessTokens() {
        when(repository.existsById(9L)).thenReturn(true);

        authService.deleteUser(9L);

        verify(repository).deleteById(9L);
        verify(denylist).revokeAllFor(9L);
    }

    @Test
    void registrationCannotCreateAnAdministrator() {
        RegisterRequest request = RegisterRequest.builder()
                .fullName("Mallory").email("mallory@example.com").password("irrelevant-value")
                .role(User.Role.ADMIN).build();

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        verify(repository, never()).save(any());
    }

    @Test
    void registrationWithoutARoleCreatesADonorAndSignsThemIn() {
        RegisterRequest request = RegisterRequest.builder()
                .fullName("Dana").email("dana@example.com").password("raw-value").build();

        AuthResponse response = authService.register(request);

        User saved = savedUser();
        assertThat(saved.getRole()).isEqualTo(User.Role.DONOR);
        assertThat(saved.getPassword()).isEqualTo("encoded-value");
        assertThat(response.getRole()).isEqualTo("DONOR");
        assertThat(response.getToken()).isEqualTo("token");
        assertThat(response.getExpiresIn()).isEqualTo(900);
    }

    @Test
    void registrationKeepsTheBeneficiaryRole() {
        authService.register(RegisterRequest.builder()
                .fullName("Ben").email("ben@example.com").password("irrelevant-value")
                .role(User.Role.BENEFICIARY).build());

        assertThat(savedUser().getRole()).isEqualTo(User.Role.BENEFICIARY);
    }

    @Test
    void anEmailCanOnlyBeRegisteredOnce() {
        when(repository.existsByEmail("dana@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(RegisterRequest.builder()
                .fullName("Dana").email("dana@example.com").password("irrelevant-value").build()))
                .isInstanceOf(ConflictException.class);

        verify(repository, never()).save(any());
    }

    @Test
    void loginSucceedsOnlyWithTheRightPassword() {
        User stored = user(5L, "dana@example.com", User.Role.DONOR);
        stored.setPassword("stored-hash");
        when(repository.findByEmail("dana@example.com")).thenReturn(Optional.of(stored));
        when(passwordEncoder.matches("right", "stored-hash")).thenReturn(true);

        assertThat(authService.authenticate(new LoginRequest("dana@example.com", "right")).getToken()).isEqualTo("token");
        assertThatThrownBy(() -> authService.authenticate(new LoginRequest("dana@example.com", "wrong")))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void anUnknownEmailStillCostsAPasswordComparison() {
        when(repository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.authenticate(new LoginRequest("nobody@example.com", "anything")))
                .isInstanceOf(BadCredentialsException.class);

        // Compared against a throwaway hash, so the answer takes as long as for a real account.
        verify(passwordEncoder).matches("anything", "encoded-value");
        verify(tokenService, never()).issue(any());
    }

    @Test
    void aUserSeesTheirOwnFullProfileButOnlyTheNameOfOthers() {
        User stored = user(5L, "dana@example.com", User.Role.DONOR);
        stored.setPassword("stored-hash");
        stored.setPhoneNumber("9000000000");
        when(repository.findById(5L)).thenReturn(Optional.of(stored));

        UserResponse own = authService.getUser(new CurrentUser(5, Set.of("DONOR"), "NONE"), 5L);
        UserResponse seenByAdmin = authService.getUser(ADMIN, 5L);
        UserResponse seenByOther = authService.getUser(new CurrentUser(6, Set.of("BENEFICIARY"), "NONE"), 5L);

        assertThat(own.email()).isEqualTo("dana@example.com");
        assertThat(seenByAdmin.phoneNumber()).isEqualTo("9000000000");
        assertThat(seenByOther.fullName()).isEqualTo("Test User");
        assertThat(seenByOther.email()).isNull();
        assertThat(seenByOther.phoneNumber()).isNull();
        assertThat(own.toString()).doesNotContain("stored-hash");
        assertThat(UserResponse.class.getRecordComponents())
                .extracting(RecordComponent::getName)
                .doesNotContain("password", "authorities");
    }

    @Test
    void readingAMissingUserIsNotFound() {
        when(repository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.getUser(ADMIN, 99L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aUserCanOnlyChangeTheirOwnKycDocument() {
        User own = user(5L, "dana@example.com", User.Role.BENEFICIARY);
        own.setVerified(true);
        when(repository.findById(5L)).thenReturn(Optional.of(own));
        CurrentUser dana = new CurrentUser(5, Set.of("BENEFICIARY"), "VERIFIED");

        assertThatThrownBy(() -> authService.updateKycUrl(dana, "someone-else@example.com", "http://x/y.pdf"))
                .isInstanceOf(AccessDeniedException.class);
        verify(repository, never()).save(any());

        authService.updateKycUrl(dana, "Dana@Example.com", "http://x/y.pdf");

        assertThat(own.getKycDocumentUrl()).isEqualTo("http://x/y.pdf");
        assertThat(own.getKycStatus()).isEqualTo("PENDING");
        assertThat(own.isVerified()).isFalse();
    }

    @Test
    void anAdministratorCanRecordKycForAnyAccount() {
        User target = user(8L, "ben@example.com", User.Role.BENEFICIARY);
        when(repository.findByEmail("ben@example.com")).thenReturn(Optional.of(target));

        authService.updateKycUrl(ADMIN, "ben@example.com", "http://x/id.pdf");

        assertThat(target.getKycDocumentUrl()).isEqualTo("http://x/id.pdf");
    }

    @Test
    void kycStatusMustBeAKnownValue() {
        assertThatThrownBy(() -> authService.verifyUser(1L, "APPROVED-BY-ME"))
                .isInstanceOf(IllegalArgumentException.class);

        verify(repository, never()).save(any());
    }

    @Test
    void verifyingAUserMarksThemVerified() {
        User stored = user(7L, "ben@example.com", User.Role.BENEFICIARY);
        when(repository.findById(7L)).thenReturn(Optional.of(stored));

        authService.verifyUser(7L, "VERIFIED");

        assertThat(stored.isVerified()).isTrue();
        assertThat(stored.getKycStatus()).isEqualTo("VERIFIED");
    }

    @Test
    void aKycFileNameCannotClimbOutOfTheUploadFolder() {
        assertThatThrownBy(() -> authService.loadKycFile("../pom.xml"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private static User user(Long id, String email, User.Role role) {
        User user = new User();
        user.setId(id);
        user.setEmail(email);
        user.setFullName("Test User");
        user.setRole(role);
        return user;
    }

    private User savedUser() {
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }
}
