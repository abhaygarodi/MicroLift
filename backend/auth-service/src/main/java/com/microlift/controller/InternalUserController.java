package com.microlift.controller;

import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.entity.User;
import com.microlift.repository.UserRepository;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Calls made by other MicroLift services, never by a browser. The gateway does not route
 * {@code /internal/**}.
 *
 * <p>The campaign service asks, while an administrator approves a campaign, whether the
 * beneficiary's identity has been checked. It passes on the administrator's access token, and
 * only administrators get an answer. The answer holds the account's role and identity-check
 * status, and no contact details.
 */
@RestController
@RequestMapping("/internal/users")
@Hidden
public class InternalUserController {

    private final UserRepository users;

    public InternalUserController(UserRepository users) {
        this.users = users;
    }

    @GetMapping("/{id}/identity")
    public IdentityStatus identity(@PathVariable Long id) {
        User user = users.findById(id).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return new IdentityStatus(user.getId(), user.getRole() == null ? null : user.getRole().name(),
                user.getKycStatus());
    }

    /** An account's role and where its identity check stands: PENDING, VERIFIED or REJECTED. */
    public record IdentityStatus(Long userId, String role, String kycStatus) {
    }
}
