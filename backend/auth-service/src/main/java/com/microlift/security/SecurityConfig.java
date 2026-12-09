package com.microlift.security;

import com.microlift.common.security.CurrentUser;
import com.microlift.common.security.JwtClaims;
import com.microlift.common.security.ServiceSecurity;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Token signing and the access rules of the auth service. Rules are checked top to bottom;
 * anything not listed needs a valid token. Ownership (a user acting on their own account)
 * is checked in the service layer, where the target is known.
 */
@Configuration
public class SecurityConfig {

    public static final String JWKS_PATH = "/.well-known/jwks.json";

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ServiceSecurity security) throws Exception {
        return security.build(http, auth -> auth
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/auth/refresh",
                        "/api/v1/auth/verify-email", "/api/v1/auth/forgot-password", "/api/v1/auth/reset-password")
                        .permitAll()
                // Public keys only: other services download them to verify tokens.
                .requestMatchers(HttpMethod.GET, JWKS_PATH).permitAll()

                .requestMatchers("/api/v1/admin/**").hasRole(CurrentUser.ADMIN)
                .requestMatchers("/api/v1/auth/verify-user/**").hasRole(CurrentUser.ADMIN)
                // Asked by the campaign service with the approving administrator's token.
                .requestMatchers("/internal/users/**").hasRole(CurrentUser.ADMIN)

                .anyRequest().authenticated());
    }

    /** The signing key has no default: the service refuses to start without one. */
    @Bean
    public JwtKeys jwtKeys(@Value("${microlift.security.jwt.private-key:}") String privateKey) {
        if (privateKey.isBlank()) {
            throw new IllegalStateException("Set microlift.security.jwt.private-key (environment variable"
                    + " JWT_PRIVATE_KEY) to a Base64 PKCS#8 RSA private key.");
        }
        return JwtKeys.fromBase64Pkcs8(privateKey);
    }

    @Bean
    public JwtEncoder jwtEncoder(JwtKeys keys) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(keys.signingKeys()));
    }

    /** This service verifies its own tokens with the key it holds; it never calls itself. */
    @Bean
    public JwtDecoder jwtDecoder(JwtKeys keys,
            @Value("${microlift.security.jwt.issuer:" + JwtClaims.DEFAULT_ISSUER + "}") String issuer) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(keys.publicKey())
                .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
        return decoder;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
