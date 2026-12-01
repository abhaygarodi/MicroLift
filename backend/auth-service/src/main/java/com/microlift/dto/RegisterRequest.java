package com.microlift.dto;

import com.microlift.entity.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class RegisterRequest {

    @NotBlank(message = "Full name is required")
    @Size(max = 255, message = "Full name is too long")
    private String fullName;

    @NotBlank(message = "Email is required")
    @Email(message = "Email is not valid")
    @Size(max = 255, message = "Email is too long")
    private String email;

    /** BCrypt reads at most 72 bytes, so longer passwords would be silently truncated. */
    @NotBlank(message = "Password is required")
    @Size(min = 8, max = 72, message = "Password must be 8 to 72 characters")
    @ToString.Exclude
    private String password;

    @Size(max = 20, message = "Phone number is too long")
    private String phoneNumber;

    /** DONOR or BENEFICIARY; defaults to DONOR. ADMIN is refused. */
    private User.Role role;
}
