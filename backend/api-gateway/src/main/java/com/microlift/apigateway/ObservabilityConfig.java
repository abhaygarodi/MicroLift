package com.microlift.apigateway;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext;

/**
 * Health checks and metric reads are neither traced nor counted as requests, as in the other
 * services (microlift-common's ObservabilityAutoConfiguration, which is for servlet services).
 */
@Configuration(proxyBeanMethods = false)
public class ObservabilityConfig {

    @Bean
    public ObservationPredicate gatewayIgnoresProbes() {
        return (name, context) -> !(context instanceof ServerRequestObservationContext request
                && isProbe(request.getCarrier().getPath().value()));
    }

    static boolean isProbe(String path) {
        return path.equals("/livez") || path.equals("/readyz") || path.equals("/actuator")
                || path.startsWith("/actuator/");
    }
}
