package com.microlift.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class AuthResponse {
    private Long id;
    /** The access token. Send it as {@code Authorization: Bearer <token>}. */
    private String token;
    /** Seconds until the access token expires. */
    private long expiresIn;
    /** Exchange it at /api/auth/refresh for a new pair. It works once; store the new one. */
    private String refreshToken;
    /** Seconds until the refresh token expires and the user must sign in again. */
    private long refreshExpiresIn;
    private String email;
    private String fullName;
    private String role;
    private boolean isVerified;
    private String kycStatus; // PENDING, VERIFIED, REJECTED
}
