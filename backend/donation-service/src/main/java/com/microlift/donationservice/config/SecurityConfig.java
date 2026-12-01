package com.microlift.donationservice.config;

import com.microlift.common.security.CurrentUser;
import com.microlift.common.security.ServiceSecurity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call what in the donation service. Nothing here is public: every call needs a
 * valid token. Ownership (a donor acting on their own donations, a beneficiary reading
 * their own payouts) is checked in the controllers.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ServiceSecurity security) throws Exception {
        return security.build(http, auth -> auth
                // Moving money out is for administrators only.
                .requestMatchers(HttpMethod.POST, "/api/payouts/request").hasRole(CurrentUser.ADMIN)
                .requestMatchers(HttpMethod.PUT, "/api/payouts/*/approve").hasRole(CurrentUser.ADMIN)
                .requestMatchers(HttpMethod.GET, "/api/payouts").hasRole(CurrentUser.ADMIN)

                .anyRequest().authenticated());
    }
}
