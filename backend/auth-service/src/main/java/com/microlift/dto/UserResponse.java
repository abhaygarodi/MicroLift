package com.microlift.dto;

import com.microlift.entity.User;
import java.time.LocalDateTime;

/**
 * What the API tells callers about a user. The entity is never returned directly, so the
 * password hash cannot leak.
 *
 * <p>{@code username} repeats the email because the current web app reads it.
 */
public record UserResponse(
        Long id,
        String fullName,
        String email,
        String username,
        boolean emailVerified,
        String phoneNumber,
        String role,
        boolean verified,
        String kycDocumentUrl,
        String kycStatus,
        LocalDateTime createdAt) {

    /** Everything: for the user themself and for administrators. */
    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getEmail(),
                user.getEmailVerifiedAt() != null,
                user.getPhoneNumber(),
                user.getRole() == null ? null : user.getRole().name(),
                user.isVerified(),
                user.getKycDocumentUrl(),
                user.getKycStatus(),
                user.getCreatedAt());
    }

    /**
     * Name only: what one signed-in user may learn about another, for example a beneficiary
     * seeing who donated. No contact details, role or KYC data.
     */
    public static UserResponse publicView(User user) {
        return new UserResponse(user.getId(), user.getFullName(), null, null, false, null, null, false, null, null,
                null);
    }
}
