package com.microlift.controller;

import com.microlift.security.JwtKeys;
import com.microlift.security.SecurityConfig;
import io.swagger.v3.oas.annotations.Hidden;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Publishes the public half of the token signing key. Other services fetch it from here,
 * inside the cluster; the gateway does not route this path.
 */
@RestController
@Hidden
public class JwksController {

    private final JwtKeys keys;

    public JwksController(JwtKeys keys) {
        this.keys = keys;
    }

    @GetMapping(SecurityConfig.JWKS_PATH)
    public Map<String, Object> jwks() {
        return keys.publicJwkSet();
    }
}
