package com.microlift.mediaservice.config;

import com.microlift.common.security.CurrentUser;
import com.microlift.common.security.ServiceSecurity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call what in the media service. Anyone can fetch a public file (a campaign
 * image). Everything else needs a valid token, and a private document is opened only for
 * its owner or an administrator, which is checked where the file is known (FileService).
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ServiceSecurity security) throws Exception {
        return security.build(http, auth -> auth
                .requestMatchers(HttpMethod.GET, "/api/v1/media/files/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/media/documents/*/access-log").hasRole(CurrentUser.ADMIN)
                .anyRequest().authenticated());
    }
}
