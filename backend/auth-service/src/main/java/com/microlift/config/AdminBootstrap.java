package com.microlift.config;

import com.microlift.entity.User;
import com.microlift.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Creates the first administrator from environment variables.
 *
 * <p>Administrators cannot be created through the public registration endpoint, so a
 * fresh installation needs one supplied by the operator. Set
 * {@code MICROLIFT_BOOTSTRAP_ADMIN_EMAIL} and {@code MICROLIFT_BOOTSTRAP_ADMIN_PASSWORD}
 * for the first start, then remove them. An existing account is never modified, and the
 * password is never logged.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    private static final int MIN_PASSWORD_LENGTH = 12;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String email;
    private final String password;

    public AdminBootstrap(UserRepository userRepository, PasswordEncoder passwordEncoder,
            @Value("${microlift.bootstrap.admin.email:}") String email,
            @Value("${microlift.bootstrap.admin.password:}") String password) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.email = email == null ? "" : email.trim();
        this.password = password == null ? "" : password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isEmpty() || password.isEmpty()) {
            return;
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException("MICROLIFT_BOOTSTRAP_ADMIN_PASSWORD must be at least "
                    + MIN_PASSWORD_LENGTH + " characters");
        }
        if (userRepository.findByEmail(email).isPresent()) {
            log.info("Bootstrap administrator already exists; leaving the account unchanged");
            return;
        }
        User admin = new User();
        admin.setEmail(email);
        admin.setFullName("Administrator");
        admin.setPassword(passwordEncoder.encode(password));
        admin.setRole(User.Role.ADMIN);
        admin.setVerified(true);
        admin.setKycStatus("VERIFIED");
        // The operator supplied this address, so it is taken as confirmed.
        admin.setEmailVerifiedAt(java.time.Instant.now());
        userRepository.save(admin);
        log.info("Bootstrap administrator created; remove the bootstrap variables from the environment");
    }
}
