package com.microlift.common.observability;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.http.server.observation.ServerRequestObservationContext;

/**
 * Health checks and metric reads are neither traced nor counted as requests. Docker,
 * Kubernetes and Prometheus call them every few seconds; traced, they would bury the
 * requests people make, and counted, they would make an idle service look busy.
 */
@AutoConfiguration
@ConditionalOnClass(ObservationPredicate.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ObservabilityAutoConfiguration {

    @Bean
    public ObservationPredicate microliftIgnoresProbes() {
        return (name, context) -> !(context instanceof ServerRequestObservationContext request
                && isProbe(request.getCarrier().getRequestURI()));
    }

    /** The paths that only machines call: Actuator, and the liveness and readiness probes. */
    public static boolean isProbe(String path) {
        return path != null && (path.equals("/livez") || path.equals("/readyz") || path.equals("/actuator")
                || path.startsWith("/actuator/"));
    }
}
