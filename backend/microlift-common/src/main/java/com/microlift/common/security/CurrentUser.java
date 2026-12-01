package com.microlift.common.security;

import java.util.List;
import java.util.Set;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * The caller, as stated by a verified access token. Services use this instead of trusting
 * any user ID sent in a request.
 */
public record CurrentUser(long id, Set<String> roles, String kycStatus) {

    public static final String ADMIN = "ADMIN";
    public static final String DONOR = "DONOR";
    public static final String BENEFICIARY = "BENEFICIARY";

    public static CurrentUser from(Jwt jwt) {
        if (jwt == null) {
            throw new AccessDeniedException("Sign in to do this.");
        }
        long id;
        try {
            id = Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw new AccessDeniedException("The token does not identify a user.");
        }
        List<String> roles = jwt.getClaimAsStringList(JwtClaims.ROLES);
        return new CurrentUser(id, roles == null ? Set.of() : Set.copyOf(roles), jwt.getClaimAsString(JwtClaims.KYC));
    }

    public boolean isAdmin() {
        return roles.contains(ADMIN);
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }

    public boolean is(Long userId) {
        return userId != null && userId == id;
    }

    /** Allows the owner of a resource and administrators; everyone else gets 403. */
    public void requireSelfOrAdmin(Long ownerId) {
        if (!isAdmin() && !is(ownerId)) {
            throw new AccessDeniedException("You are not allowed to do this.");
        }
    }
}
