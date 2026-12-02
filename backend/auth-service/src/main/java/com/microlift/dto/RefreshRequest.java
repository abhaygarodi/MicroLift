package com.microlift.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RefreshRequest(
        @NotBlank(message = "Refresh token is required")
        @Size(max = 200, message = "Refresh token is not valid")
        String refreshToken) {

    /** Never print the token. */
    @Override
    public String toString() {
        return "RefreshRequest[refreshToken=***]";
    }
}
