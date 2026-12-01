package com.microlift.mediaservice.config;

import com.microlift.common.security.ServiceSecurity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call what in the media service: anyone can fetch a file by its (unguessable)
 * name, since campaign pictures are public; uploading needs a valid token.
 *
 * <p>Identity documents still share this store. They move to a private, access-checked
 * store in the files phase (see docs/adr/0006).
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ServiceSecurity security) throws Exception {
        return security.build(http, auth -> auth
                .requestMatchers(HttpMethod.GET, "/api/media/files/**").permitAll()
                .anyRequest().authenticated());
    }
}
