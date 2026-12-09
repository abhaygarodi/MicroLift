package com.microlift.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.microlift.common.error.ConflictException;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.files.MediaFiles;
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
    private static final String FILE_ID = "0b0e7a52-6f0c-4c53-9a4e-2f6f8f2f1a11";
    private static final String SENT_ADDRESS = "http://localhost:8080/api/v1/media/documents/" + FILE_ID;
    private static final String KEPT_ADDRESS = "https://api.microlift.example/api/v1/media/documents/" + FILE_ID;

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

    @Mock
    private AccountService accounts;

    @Mock
    private MediaFiles mediaFiles;

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        lenient().when(passwordEncoder.encode(anyString())).thenReturn("encoded-value");
        lenient().when(tokenService.issue(any())).thenReturn(new TokenService.IssuedToken("token", 900));
        lenient().when(refreshTokens.issue(any())).thenReturn("refresh-token");
        lenient().when(refreshTokens.lifetimeSeconds()).thenReturn(1_209_600L);
        lenient().when(repository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        authService = new AuthServiceImpl(repository, passwordEncoder, tokenService, refreshTokens, denylist,
                loginAttempts, accounts, mediaFiles);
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
        verify(accounts, never()).sendVerification(any());
    }

    @Test
    void registrationWithoutARoleCreatesADonorSignsThemInAndEmailsAConfirmationLink() {
        RegisterRequest request = RegisterRequest.builder()
                .fullName("Dana").email("dana@example.com").password("raw-value").build();

        AuthResponse response = authService.register(request);

        User saved = savedUser();
        assertThat(saved.getRole()).isEqualTo(User.Role.DONOR);
        assertThat(saved.getPassword()).isEqualTo("encoded-value");
        assertThat(response.getRole()).isEqualTo("DONOR");
        assertThat(response.getToken()).isEqualTo("token");
        assertThat(response.getExpiresIn()).isEqualTo(900);
        assertThat(response.getRefreshToken()).isEqualTo("refresh-token");
        assertThat(response.isEmailVerified()).isFalse();
        assertThat(response.toString()).doesNotContain("refresh-token");
        verify(accounts).sendVerification(saved);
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
    void signingInStartsASessionAndCountsFailuresPerAddress() {
        User stored = user(5L, "dana@example.com", User.Role.DONOR);
        stored.setPassword("stored-hash");
        stored.setEmailVerifiedAt(Instant.parse("2026-11-30T09:00:00Z"));
        when(repository.findByEmail("dana@example.com")).thenReturn(Optional.of(stored));
        when(passwordEncoder.matches("right", "stored-hash")).thenReturn(true);

        AuthResponse response = authService.authenticate(new LoginRequest("dana@example.com", "right"));

        assertThat(response.getToken()).isEqualTo("token");
        assertThat(response.getRefreshToken()).isEqualTo("refresh-token");
        assertThat(response.getRefreshExpiresIn()).isEqualTo(1_209_600L);
        assertThat(response.isEmailVerified()).isTrue();
        verify(loginAttempts).recordSuccess("dana@example.com");
        verify(refreshTokens).issue(5L);

        assertThatThrownBy(() -> authService.authenticate(new LoginRequest("dana@example.com", "wrong")))
                .isInstanceOf(BadCredentialsException.class);
        verify(loginAttempts).recordFailure("dana@example.com");
        verify(loginAttempts, times(2)).requireNotLocked("dana@example.com");
    }

    @Test
    void anUnknownEmailStillCostsAPasswordComparison() {
        when(repository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.authenticate(new LoginRequest("nobody@example.com", "anything")))
                .isInstanceOf(BadCredentialsException.class);

        // Compared against a throwaway hash, so the answer takes as long as for a real account.
        verify(passwordEncoder).matches("anything", "encoded-value");
        verify(tokenService, never()).issue(any());
        verify(loginAttempts).recordFailure("nobody@example.com");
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

        assertThatThrownBy(() -> authService.updateKycUrl(dana, "someone-else@example.com", SENT_ADDRESS))
                .isInstanceOf(AccessDeniedException.class);
        verify(repository, never()).save(any());
        verifyNoInteractions(mediaFiles);

        when(mediaFiles.require(eq(SENT_ADDRESS), eq(MediaFiles.KYC_DOCUMENT), anyString(), any(Long[].class)))
                .thenReturn(document(5));
        authService.updateKycUrl(dana, "Dana@Example.com", SENT_ADDRESS);

        // What is kept is the address the media service gives the file, not what the client sent.
        assertThat(own.getKycDocumentUrl()).isEqualTo(KEPT_ADDRESS);
        assertThat(own.getKycStatus()).isEqualTo("PENDING");
        assertThat(own.isVerified()).isFalse();
        // The file must have been uploaded by the account's owner (here also the caller).
        verify(mediaFiles).require(SENT_ADDRESS, MediaFiles.KYC_DOCUMENT, "The KYC document", 5L, 5L);
    }

    @Test
    void anAdministratorCanRecordKycForAnyAccount() {
        User target = user(8L, "ben@example.com", User.Role.BENEFICIARY);
        when(repository.findByEmail("ben@example.com")).thenReturn(Optional.of(target));
        when(mediaFiles.require(eq(SENT_ADDRESS), eq(MediaFiles.KYC_DOCUMENT), anyString(), any(Long[].class)))
                .thenReturn(document(8));

        authService.updateKycUrl(ADMIN, "ben@example.com", SENT_ADDRESS);

        assertThat(target.getKycDocumentUrl()).isEqualTo(KEPT_ADDRESS);
        // Uploaded by the account's owner, or by the administrator acting for them.
        verify(mediaFiles).require(SENT_ADDRESS, MediaFiles.KYC_DOCUMENT, "The KYC document", 8L, 1L);
    }

    @Test
    void aDocumentTheMediaServiceDoesNotVouchForIsNotRecorded() {
        User own = user(5L, "dana@example.com", User.Role.BENEFICIARY);
        own.setVerified(true);
        own.setKycStatus("VERIFIED");
        when(repository.findById(5L)).thenReturn(Optional.of(own));
        when(mediaFiles.require(anyString(), anyString(), anyString(), any(Long[].class)))
                .thenThrow(new IllegalArgumentException("The KYC document was not found. Upload it again."));

        assertThatThrownBy(() -> authService.updateKycUrl(new CurrentUser(5, Set.of("BENEFICIARY"), "VERIFIED"),
                "dana@example.com", "http://somewhere-else.example/id.pdf"))
                .isInstanceOf(IllegalArgumentException.class);

        verify(repository, never()).save(any());
        assertThat(own.getKycDocumentUrl()).isNull();
        assertThat(own.getKycStatus()).isEqualTo("VERIFIED");
        assertThat(own.isVerified()).isTrue();
    }

    private static MediaFiles.UploadedFile document(long ownerId) {
        return new MediaFiles.UploadedFile(FILE_ID, ownerId, MediaFiles.KYC_DOCUMENT, "READY", "application/pdf", 1024,
                KEPT_ADDRESS);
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
