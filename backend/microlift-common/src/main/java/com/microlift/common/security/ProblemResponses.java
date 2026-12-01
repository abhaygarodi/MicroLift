package com.microlift.common.security;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

/**
 * Answers requests that the security filters reject before they reach a controller, in the
 * same problem-details shape as every other error.
 */
public final class ProblemResponses {

    private ProblemResponses() {
    }

    /** No token, or a token that is expired, malformed or signed by someone else. */
    public static AuthenticationEntryPoint unauthorized() {
        return (request, response, failure) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            write(response, HttpStatus.UNAUTHORIZED, "Unauthorized", "The credentials are missing or not valid.");
        };
    }

    /** A valid token whose user may not do this. */
    public static AccessDeniedHandler forbidden() {
        return (request, response, denied) ->
                write(response, HttpStatus.FORBIDDEN, "Forbidden", "You are not allowed to do this.");
    }

    private static void write(HttpServletResponse response, HttpStatus status, String title, String detail)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        // Fixed texts only, so no escaping is needed.
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":" + status.value()
                + ",\"detail\":\"" + detail + "\"}");
    }
}
