package com.microlift.security;

import org.springframework.security.authentication.BadCredentialsException;

/** The refresh token is unknown, expired, revoked or was already used. Answered with 401. */
public class InvalidRefreshTokenException extends BadCredentialsException {

    public InvalidRefreshTokenException(String message) {
        super(message);
    }
}
