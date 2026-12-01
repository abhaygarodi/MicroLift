package com.microlift.service;

import com.microlift.dto.AuthResponse;
import com.microlift.dto.LoginRequest;
import com.microlift.dto.RegisterRequest;
import com.microlift.dto.UserResponse;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

public interface AuthService {

    AuthResponse register(RegisterRequest request);

    AuthResponse authenticate(LoginRequest request);

    void uploadKyc(String email, MultipartFile file);

    void updateKycUrl(String email, String kycUrl);

    void verifyUser(Long userId, String status);

    UserResponse getUserById(Long userId);

    Resource loadKycFile(String fileName);

    List<UserResponse> getAllBeneficiaries();

    void deleteUser(Long userId);
}
