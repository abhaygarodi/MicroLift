package com.microlift.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.microlift.entity.User;
import com.microlift.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AdminBootstrapTest {

    private static final String EMAIL = "ops@example.com";
    private static final String LONG_ENOUGH = "a-long-enough-value";

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Test
    void doesNothingWhenTheVariablesAreNotSet() {
        new AdminBootstrap(userRepository, passwordEncoder, "", "").run(null);
        new AdminBootstrap(userRepository, passwordEncoder, EMAIL, "").run(null);
        new AdminBootstrap(userRepository, passwordEncoder, null, null).run(null);

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void refusesAShortPassword() {
        AdminBootstrap bootstrap = new AdminBootstrap(userRepository, passwordEncoder, EMAIL, "short");

        assertThatThrownBy(() -> bootstrap.run(null)).isInstanceOf(IllegalStateException.class);

        verify(userRepository, never()).save(any());
    }

    @Test
    void neverChangesAnExistingAccount() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(new User()));

        new AdminBootstrap(userRepository, passwordEncoder, EMAIL, LONG_ENOUGH).run(null);

        verify(userRepository, never()).save(any());
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void createsAnAdministratorWithAnEncodedPassword() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(passwordEncoder.encode(LONG_ENOUGH)).thenReturn("encoded-value");

        new AdminBootstrap(userRepository, passwordEncoder, " " + EMAIL + " ", LONG_ENOUGH).run(null);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User admin = captor.getValue();
        assertThat(admin.getEmail()).isEqualTo(EMAIL);
        assertThat(admin.getRole()).isEqualTo(User.Role.ADMIN);
        assertThat(admin.getPassword()).isEqualTo("encoded-value");
        assertThat(admin.isVerified()).isTrue();
    }
}
