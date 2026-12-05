package com.microlift.donationservice.config;

import com.microlift.common.security.CurrentUser;
import com.microlift.common.security.ServiceSecurity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call what in the donation service. Apart from the payment provider's signed
 * notifications, nothing here is public: every call needs a valid token. Ownership (a donor
 * acting on their own donations, a beneficiary reading their own payouts) is checked in the
 * controllers.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ServiceSecurity security) throws Exception {
        return security.build(http, auth -> auth
                // The payment provider proves itself with a signature over the body, not a token.
                .requestMatchers(HttpMethod.POST, "/api/v1/webhooks/**").permitAll()

                // Moving money out is for administrators only.
                .requestMatchers(HttpMethod.POST, "/api/payouts", "/api/payouts/request").hasRole(CurrentUser.ADMIN)
                .requestMatchers(HttpMethod.PUT, "/api/payouts/**").hasRole(CurrentUser.ADMIN)
                .requestMatchers(HttpMethod.GET, "/api/payouts").hasRole(CurrentUser.ADMIN)

                // The reconciliation shows where the books do not add up.
                .requestMatchers("/api/reconciliation/**").hasRole(CurrentUser.ADMIN)

                .anyRequest().authenticated());
    }
}
