package com.microlift.campaignservice.config;

import com.microlift.common.security.CurrentUser;
import com.microlift.common.security.ServiceSecurity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call what in the campaign service. Rules are checked top to bottom; anything not
 * listed needs a valid token. Ownership (a beneficiary acting on their own campaign) is
 * checked in the controller, where the campaign is known.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ServiceSecurity security) throws Exception {
        return security.build(http, auth -> auth
                // Browsing is public: the lists of open and funded campaigns, the platform's figures
                // and a single campaign.
                .requestMatchers(HttpMethod.GET, "/api/v1/campaigns/active", "/api/v1/campaigns/completed",
                        "/api/v1/campaigns/summary", "/api/v1/campaigns/{id:\\d+}").permitAll()

                // Asked by the donation service's nightly reconciliation, which acts for no user.
                // Not routed by the gateway; the answer is totals the public pages already show.
                .requestMatchers(HttpMethod.GET, "/internal/campaigns/raised-totals").permitAll()

                .requestMatchers(HttpMethod.GET, "/api/v1/campaigns/pending", "/api/v1/campaigns/payable")
                        .hasRole(CurrentUser.ADMIN)
                .requestMatchers(HttpMethod.POST, "/api/v1/campaigns/*/verify").hasRole(CurrentUser.ADMIN)
                .requestMatchers(HttpMethod.DELETE, "/api/v1/campaigns/*").hasRole(CurrentUser.ADMIN)
                .requestMatchers(HttpMethod.POST, "/api/v1/campaigns")
                        .hasAnyRole(CurrentUser.BENEFICIARY, CurrentUser.ADMIN)

                .anyRequest().authenticated());
    }
}
