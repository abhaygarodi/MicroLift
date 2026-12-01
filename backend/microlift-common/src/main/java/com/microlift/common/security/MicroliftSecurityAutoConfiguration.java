package com.microlift.common.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

/**
 * Makes every servlet service a resource server: it accepts only access tokens signed by
 * the auth service and reads the caller's roles from them.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(JwtDecoder.class)
public class MicroliftSecurityAutoConfiguration {

    /**
     * Verifies tokens with the public keys the auth service publishes. The keys are fetched
     * on first use and cached, so a service starts even while the auth service is still down.
     * The auth service itself, and tests, supply their own decoder instead.
     */
    @Bean
    @ConditionalOnMissingBean
    public JwtDecoder jwtDecoder(
            @Value("${microlift.security.jwt.jwks-uri:}") String jwksUri,
            @Value("${microlift.security.jwt.issuer:" + JwtClaims.DEFAULT_ISSUER + "}") String issuer) {
        if (jwksUri.isBlank()) {
            throw new IllegalStateException("Set microlift.security.jwt.jwks-uri (environment variable JWT_JWKS_URI)"
                    + " to the address of the auth service's public keys.");
        }
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwksUri)
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
        return decoder;
    }

    /** Turns the {@code roles} claim into authorities such as {@code ROLE_ADMIN}. */
    @Bean
    @ConditionalOnMissingBean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(JwtClaims.ROLES);
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    @Bean
    @ConditionalOnMissingBean
    public ServiceSecurity serviceSecurity(JwtAuthenticationConverter jwtAuthenticationConverter) {
        return new ServiceSecurity(jwtAuthenticationConverter);
    }
}
