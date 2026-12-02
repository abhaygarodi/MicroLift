package com.microlift.service;

import com.microlift.common.security.CurrentUser;
import com.microlift.dto.AuthResponse;
import com.microlift.dto.LoginRequest;
import com.microlift.dto.RegisterRequest;
import com.microlift.dto.UserResponse;
import java.time.Instant;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

public interface AuthService {

    AuthResponse register(RegisterRequest request);

    AuthResponse authenticate(LoginRequest request);

    /** Exchanges a refresh token for a new access token and a new refresh token. */
    AuthResponse refresh(String refreshToken);

    /** Ends a session: cancels the access token in use and, if given, the refresh token family. */
    void logout(String accessTokenId, Instant accessTokenExpiresAt, String refreshToken);

    /** Stores a KYC document for the account with this email; only its owner or an administrator may. */
    void uploadKyc(CurrentUser caller, String email, MultipartFile file);

    /** Records an uploaded KYC document for the account with this email; only its owner or an administrator may. */
    void updateKycUrl(CurrentUser caller, String email, String kycUrl);

    void verifyUser(Long userId, String status);

    /** The full profile for the user themself or an administrator; otherwise the name only. */
    UserResponse getUser(CurrentUser caller, Long userId);

    Resource loadKycFile(String fileName);

    List<UserResponse> getAllBeneficiaries();

    void deleteUser(Long userId);
}
