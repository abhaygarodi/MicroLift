package com.microlift.apigateway;

import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

/**
 * The first check on every request from outside. The gateway lets a short list of public
 * paths through and requires a valid access token for everything else, so an unsigned or
 * expired request never reaches a service.
 *
 * <p>This is a coarse check only. Each service verifies the token again and decides what
 * the caller may do; nothing behind the gateway trusts it blindly.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, CorsConfigurationSource cors) {
        return http
                // Tokens travel in a header, not a cookie, so there is no session to forge a request against.
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .cors(spec -> spec.configurationSource(cors))
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(HttpMethod.OPTIONS).permitAll()
                        // Probes on the gateway's own port; health and metrics on the management port,
                        // which the load balancer never reaches.
                        .pathMatchers("/livez", "/readyz", "/actuator/health/**", "/actuator/prometheus").permitAll()
                        .pathMatchers("/swagger-ui.html", "/swagger-ui/**", "/webjars/**", "/v3/api-docs/**",
                                "/api-docs/**").permitAll()

                        .pathMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/auth/refresh",
                                "/api/v1/auth/verify-email", "/api/v1/auth/forgot-password",
                                "/api/v1/auth/reset-password").permitAll()
                        .pathMatchers(HttpMethod.GET, "/api/v1/campaigns/active", "/api/v1/campaigns/completed",
                                "/api/v1/campaigns/summary", "/api/v1/campaigns/{id:\\d+}").permitAll()
                        .pathMatchers(HttpMethod.GET, "/api/v1/media/files/**").permitAll()
                        // The payment provider signs its notifications; the donation service checks that.
                        .pathMatchers(HttpMethod.POST, "/api/v1/webhooks/**").permitAll()

                        .anyExchange().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults()))
                .build();
    }

    /**
     * Verifies tokens with the public keys the auth service publishes. The keys are fetched
     * on first use and cached, so the gateway starts even while the auth service is down.
     */
    @Bean
    public ReactiveJwtDecoder jwtDecoder(
            @Value("${microlift.security.jwt.jwks-uri}") String jwksUri,
            @Value("${microlift.security.jwt.issuer}") String issuer) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwksUri)
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
        return decoder;
    }

    /**
     * Web addresses allowed to call the API from a page in a browser. None by default: the web
     * app calls the gateway from its own server, so no browser needs to.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${microlift.gateway.cors.allowed-origins}") List<String> allowedOrigins) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(
                List.of("Authorization", "Content-Type", "Accept", "X-Requested-With", "Idempotency-Key"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
