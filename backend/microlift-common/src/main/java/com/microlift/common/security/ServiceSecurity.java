package com.microlift.common.security;

import jakarta.servlet.DispatcherType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Builds the security filter chain every MicroLift service uses, so the services differ
 * only in their access rules.
 *
 * <p>What is the same everywhere: bearer tokens verified against the auth service's public
 * key, no sessions, problem-details answers for 401 and 403, and public health and API
 * documentation endpoints. A service passes its own rules, which must end with a rule for
 * {@code anyRequest()}.
 */
public class ServiceSecurity {

    /** The registry type Spring Security hands to an access-rules lambda. */
    public interface Rules extends
            Customizer<AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry> {
    }

    private final JwtAuthenticationConverter jwtAuthenticationConverter;

    public ServiceSecurity(JwtAuthenticationConverter jwtAuthenticationConverter) {
        this.jwtAuthenticationConverter = jwtAuthenticationConverter;
    }

    public SecurityFilterChain build(HttpSecurity http, Rules rules) throws Exception {
        http
                // Tokens travel in a header, not a cookie, so there is no session to forge a request against.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    // The container's internal error forward must not be checked again.
                    auth.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll();
                    // Probes on the service's own port; health and metrics on the management port,
                    // which no route or load balancer leads to (microlift-observability.properties).
                    auth.requestMatchers("/livez", "/readyz", "/actuator/health/**", "/actuator/prometheus").permitAll();
                    auth.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    rules.customize(auth);
                })
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
                        .authenticationEntryPoint(ProblemResponses.unauthorized())
                        .accessDeniedHandler(ProblemResponses.forbidden()))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(ProblemResponses.unauthorized())
                        .accessDeniedHandler(ProblemResponses.forbidden()));
        return http.build();
    }
}
