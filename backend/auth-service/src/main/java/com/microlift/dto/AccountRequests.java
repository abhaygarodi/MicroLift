package com.microlift.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request bodies of the email-verification and password endpoints. None of them prints a secret. */
public final class AccountRequests {

    private AccountRequests() {
    }

    /** The token from an emailed link. */
    public record LinkToken(
            @NotBlank(message = "The link is not complete")
            @Size(max = 200, message = "The link is not valid")
            String token) {

        @Override
        public String toString() {
            return "LinkToken[token=***]";
        }
    }

    public record ForgotPassword(
            @NotBlank(message = "Email is required")
            @Email(message = "Email is not valid")
            @Size(max = 255, message = "Email is too long")
            String email) {

        @Override
        public String toString() {
            return "ForgotPassword[email=***]";
        }
    }

    public record ResetPassword(
            @NotBlank(message = "The link is not complete")
            @Size(max = 200, message = "The link is not valid")
            String token,

            @NotBlank(message = "New password is required")
            @Size(min = 8, max = 72, message = "Password must be 8 to 72 characters")
            String newPassword) {

        @Override
        public String toString() {
            return "ResetPassword[token=***, newPassword=***]";
        }
    }

    /** A new administrator. They choose their own password from an emailed link. */
    public record InviteAdministrator(
            @NotBlank(message = "Full name is required")
            @Size(max = 255, message = "Full name is too long")
            String fullName,

            @NotBlank(message = "Email is required")
            @Email(message = "Email is not valid")
            @Size(max = 255, message = "Email is too long")
            String email) {

        @Override
        public String toString() {
            return "InviteAdministrator[email=***]";
        }
    }

    public record ChangePassword(
            @NotBlank(message = "Current password is required")
            String currentPassword,

            @NotBlank(message = "New password is required")
            @Size(min = 8, max = 72, message = "Password must be 8 to 72 characters")
            String newPassword) {

        @Override
        public String toString() {
            return "ChangePassword[currentPassword=***, newPassword=***]";
        }
    }
}
