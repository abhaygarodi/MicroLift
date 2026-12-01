package com.microlift.common.security;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/** Import in an integration test so the service trusts tokens from {@link TestTokens}. */
@TestConfiguration(proxyBeanMethods = false)
public class TestJwtDecoderConfig {

    @Bean
    JwtDecoder jwtDecoder() {
        return TestTokens.decoder();
    }
}
