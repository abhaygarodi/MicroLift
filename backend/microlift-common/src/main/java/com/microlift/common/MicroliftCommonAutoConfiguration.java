package com.microlift.common;

import com.microlift.common.audit.AuditLog;
import com.microlift.common.audit.AuditSink;
import com.microlift.common.audit.LoggingAuditSink;
import com.microlift.common.error.ApiExceptionHandler;
import com.microlift.common.error.SecurityExceptionHandler;
import com.microlift.common.files.MediaFiles;
import com.microlift.common.warmup.RequestWarmUp;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.web.client.RestClient;

/**
 * Wires the shared behaviour into any servlet service that depends on this module:
 * the problem-details error format and a described OpenAPI document.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class MicroliftCommonAutoConfiguration {

    private static final String BEARER = "bearer";

    @Bean
    @ConditionalOnMissingBean
    public ApiExceptionHandler apiExceptionHandler() {
        return new ApiExceptionHandler();
    }

    /** Every service writes its audit trail to the log stream; a service may add more sinks. */
    @Bean
    @ConditionalOnMissingBean
    public LoggingAuditSink loggingAuditSink() {
        return new LoggingAuditSink();
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditLog auditLog(List<AuditSink> sinks) {
        return new AuditLog(sinks);
    }

    /** The requests a service sends itself while starting (see RequestWarmUp). */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = "microlift.warm-up.enabled", havingValue = "true", matchIfMissing = true)
    public RequestWarmUp requestWarmUp(Environment environment,
            @Value("${microlift.warm-up.timeout:30s}") Duration timeout) {
        List<String> requests = Binder.get(environment)
                .bind("microlift.warm-up.requests", Bindable.listOf(String.class))
                .orElse(List.of());
        return new RequestWarmUp(environment, requests, timeout);
    }

    /**
     * For services that accept uploaded files: they set the media service's address and get
     * the means to check a file before they refer to it.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken")
    @ConditionalOnProperty("microlift.services.media.url")
    static class UploadedFiles {

        @Bean
        @ConditionalOnMissingBean
        MediaFiles mediaFiles(ObjectProvider<RestClient.Builder> builders,
                @Value("${microlift.services.media.url}") String baseUrl,
                @Value("${microlift.services.media.connect-timeout:2s}") Duration connectTimeout,
                @Value("${microlift.services.media.read-timeout:5s}") Duration readTimeout) {
            return new MediaFiles(builders.getIfAvailable(RestClient::builder), baseUrl, connectTimeout, readTimeout);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.security.core.AuthenticationException")
    static class SecurityErrors {

        @Bean
        @ConditionalOnMissingBean
        SecurityExceptionHandler securityExceptionHandler() {
            return new SecurityExceptionHandler();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(OpenAPI.class)
    static class ApiDocs {

        /**
         * The server is relative, so "Try it out" in Swagger UI calls whichever host served
         * the page (the gateway) instead of an internal service address.
         */
        @Bean
        @ConditionalOnMissingBean
        OpenAPI microliftOpenApi(@Value("${spring.application.name:service}") String serviceName) {
            return new OpenAPI()
                    .info(new Info().title("MicroLift " + serviceName).version("v2")
                            .description("Errors use RFC 9457 problem details (application/problem+json)."))
                    .servers(List.of(new Server().url("/")))
                    .components(new Components().addSecuritySchemes(BEARER,
                            new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme(BEARER).bearerFormat("JWT")))
                    .addSecurityItem(new SecurityRequirement().addList(BEARER));
        }
    }
}
