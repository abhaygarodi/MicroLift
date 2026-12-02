package com.microlift.controller;

import com.microlift.common.security.CurrentUser;
import com.microlift.dto.AccountRequests;
import com.microlift.dto.AuthResponse;
import com.microlift.dto.KycUpdateRequest;
import com.microlift.dto.LoginRequest;
import com.microlift.dto.LogoutRequest;
import com.microlift.dto.RefreshRequest;
import com.microlift.dto.RegisterRequest;
import com.microlift.dto.UserResponse;
import com.microlift.service.AccountService;
import com.microlift.service.AdminUserService;
import com.microlift.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Accounts", description = "Registration, sessions, email verification, passwords and KYC")
public class AuthController {

    private final AuthService authService;
    private final AccountService accountService;
    private final AdminUserService adminUserService;

    public AuthController(AuthService authService, AccountService accountService, AdminUserService adminUserService) {
        this.authService = authService;
        this.accountService = accountService;
        this.adminUserService = adminUserService;
    }

    @PostMapping("/register")
    @Operation(summary = "Create a donor or beneficiary account, sign in, and email a confirmation link")
    @SecurityRequirements
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    @Operation(summary = "Sign in and receive an access token and a refresh token")
    @SecurityRequirements
    public AuthResponse authenticate(@Valid @RequestBody LoginRequest request) {
        return authService.authenticate(request);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Exchange a refresh token for a new access token and a new refresh token")
    @SecurityRequirements
    public AuthResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return authService.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    @Operation(summary = "Sign out: cancels the access token in use and the session of the given refresh token")
    public void logout(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody(required = false) LogoutRequest request) {
        authService.logout(jwt.getId(), jwt.getExpiresAt(), request == null ? null : request.refreshToken());
    }

    @PostMapping("/verify-email")
    @Operation(summary = "Confirm an email address with the token from the emailed link")
    @SecurityRequirements
    public void verifyEmail(@Valid @RequestBody AccountRequests.LinkToken request) {
        accountService.verifyEmail(request.token());
    }

    @PostMapping("/resend-verification")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Email a new confirmation link to your own address")
    public void resendVerification(@AuthenticationPrincipal Jwt jwt) {
        accountService.resendVerification(CurrentUser.from(jwt));
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Email a password-reset link. The answer is the same whether or not the address has an account")
    @SecurityRequirements
    public void forgotPassword(@Valid @RequestBody AccountRequests.ForgotPassword request) {
        accountService.forgotPassword(request.email());
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Set a new password with the token from the emailed link; signs out every device")
    @SecurityRequirements
    public void resetPassword(@Valid @RequestBody AccountRequests.ResetPassword request) {
        accountService.resetPassword(request.token(), request.newPassword());
    }

    @PostMapping("/change-password")
    @Operation(summary = "Change your password; signs out every device, including this one")
    public void changePassword(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody AccountRequests.ChangePassword request) {
        accountService.changePassword(CurrentUser.from(jwt), request.currentPassword(), request.newPassword());
    }

    @PostMapping(value = "/upload-kyc", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload a KYC document for your own account (administrators: any account)")
    public void uploadKyc(@AuthenticationPrincipal Jwt jwt,
            @RequestParam("email") String email,
            @RequestParam("file") MultipartFile file) {
        authService.uploadKyc(CurrentUser.from(jwt), email, file);
    }

    @PostMapping("/update-kyc")
    @Operation(summary = "Record an uploaded KYC document for your own account (administrators: any account)")
    public void updateKyc(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody KycUpdateRequest request) {
        authService.updateKycUrl(CurrentUser.from(jwt), request.getEmail(), request.getKycUrl());
    }

    @PostMapping("/verify-user/{userId}")
    @Operation(summary = "Set the KYC status of a user (administrators)")
    public void verifyUser(@AuthenticationPrincipal Jwt jwt, @PathVariable Long userId, @RequestParam String status) {
        adminUserService.reviewKyc(CurrentUser.from(jwt), userId, status);
    }

    @GetMapping("/users/{userId}")
    @Operation(summary = "Read a user: the full profile for yourself or an administrator, otherwise the name only")
    public UserResponse getUser(@AuthenticationPrincipal Jwt jwt, @PathVariable Long userId) {
        return authService.getUser(CurrentUser.from(jwt), userId);
    }

    @GetMapping("/kyc-files/{fileName:.+}")
    @Operation(summary = "Download a KYC document (administrators); each download is recorded")
    public ResponseEntity<Resource> getKycFile(@AuthenticationPrincipal Jwt jwt, @PathVariable String fileName) {
        Resource file = adminUserService.loadKycFile(CurrentUser.from(jwt), fileName);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + file.getFilename() + "\"")
                .body(file);
    }
}
