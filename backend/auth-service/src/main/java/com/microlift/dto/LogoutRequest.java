package com.microlift.dto;

import jakarta.validation.constraints.Size;

/** The refresh token of the session to end. Optional: without it only the access token is cancelled. */
public record LogoutRequest(
        @Size(max = 200, message = "Refresh token is not valid")
        String refreshToken) {

    /** Never print the token. */
    @Override
    public String toString() {
        return "LogoutRequest[refreshToken=***]";
    }
}
