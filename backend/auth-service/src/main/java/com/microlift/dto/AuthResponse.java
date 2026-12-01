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
    private String email;
    private String fullName;
    private String role;
    private boolean isVerified;
    private String kycStatus; // PENDING, VERIFIED, REJECTED
}
