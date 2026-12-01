package com.microlift.dto;

import com.microlift.entity.User;
import java.time.LocalDateTime;

/**
 * What the API tells callers about a user. The entity is never returned directly, so the
 * password hash and security internals cannot leak.
 *
 * <p>{@code username} repeats the email because the current web app reads it.
 */
public record UserResponse(
        Long id,
        String fullName,
        String email,
        String username,
        String phoneNumber,
        String role,
        boolean verified,
        String kycDocumentUrl,
        String kycStatus,
        LocalDateTime createdAt) {

    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getEmail(),
                user.getPhoneNumber(),
                user.getRole() == null ? null : user.getRole().name(),
                user.isVerified(),
                user.getKycDocumentUrl(),
                user.getKycStatus(),
                user.getCreatedAt());
    }
}
