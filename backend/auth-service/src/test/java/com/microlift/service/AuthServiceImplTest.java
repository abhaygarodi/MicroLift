package com.microlift.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.microlift.dto.AuthResponse;
import com.microlift.dto.RegisterRequest;
import com.microlift.entity.User;
import com.microlift.repository.UserRepository;
import com.microlift.securityconfig.JwtService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private UserRepository repository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @Mock
    private AuthenticationManager authenticationManager;

    @InjectMocks
    private AuthServiceImpl authService;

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
    void registrationWithoutARoleCreatesADonor() {
        RegisterRequest request = RegisterRequest.builder()
                .fullName("Dana").email("dana@example.com").password("irrelevant-value").build();
        stubSuccessfulLogin("dana@example.com", User.Role.DONOR);

        AuthResponse response = authService.register(request);

        assertThat(savedUser().getRole()).isEqualTo(User.Role.DONOR);
        assertThat(response.getRole()).isEqualTo("DONOR");
    }

    @Test
    void registrationKeepsTheBeneficiaryRole() {
        RegisterRequest request = RegisterRequest.builder()
                .fullName("Ben").email("ben@example.com").password("irrelevant-value")
                .role(User.Role.BENEFICIARY).build();
        stubSuccessfulLogin("ben@example.com", User.Role.BENEFICIARY);

        authService.register(request);

        assertThat(savedUser().getRole()).isEqualTo(User.Role.BENEFICIARY);
    }

    @Test
    void registrationStoresTheEncodedPasswordNotTheRawOne() {
        RegisterRequest request = RegisterRequest.builder()
                .fullName("Dana").email("dana@example.com").password("raw-value").build();
        when(passwordEncoder.encode("raw-value")).thenReturn("encoded-value");
        stubSuccessfulLogin("dana@example.com", User.Role.DONOR);

        authService.register(request);

        assertThat(savedUser().getPassword()).isEqualTo("encoded-value");
    }

    private void stubSuccessfulLogin(String email, User.Role role) {
        User stored = new User();
        stored.setId(1L);
        stored.setEmail(email);
        stored.setRole(role);
        when(repository.findByEmail(email)).thenReturn(Optional.of(stored));
        when(jwtService.generateToken(stored)).thenReturn("token");
    }

    private User savedUser() {
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }
}
