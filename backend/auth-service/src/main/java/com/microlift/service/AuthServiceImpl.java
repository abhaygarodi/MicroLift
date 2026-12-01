package com.microlift.service;

import com.microlift.common.error.ConflictException;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.dto.AuthResponse;
import com.microlift.dto.LoginRequest;
import com.microlift.dto.RegisterRequest;
import com.microlift.dto.UserResponse;
import com.microlift.entity.KycStatus;
import com.microlift.entity.User;
import com.microlift.repository.UserRepository;
import com.microlift.securityconfig.JwtService;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class AuthServiceImpl implements AuthService {

    private static final String UPLOAD_DIR = "uploads";
    private static final Set<String> KYC_EXTENSIONS = Set.of("pdf", "png", "jpg", "jpeg", "webp");

    private final UserRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;

    public AuthServiceImpl(UserRepository repository, PasswordEncoder passwordEncoder, JwtService jwtService,
            AuthenticationManager authenticationManager) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.authenticationManager = authenticationManager;
    }

    @Override
    public AuthResponse register(RegisterRequest request) {
        User.Role role = request.getRole() == null ? User.Role.DONOR : request.getRole();
        if (role == User.Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Administrator accounts cannot be created through registration");
        }
        if (repository.existsByEmail(request.getEmail())) {
            throw new ConflictException("An account with this email already exists");
        }
        var user = User.builder().fullName(request.getFullName()).email(request.getEmail())
                .password(passwordEncoder.encode(request.getPassword())).phoneNumber(request.getPhoneNumber())
                .role(role).build();
        repository.save(user);
        return authenticate(new LoginRequest(request.getEmail(), request.getPassword()));
    }

    @Override
    public AuthResponse authenticate(LoginRequest request) {
        // Throws an AuthenticationException (answered with 401) when the credentials are wrong.
        authenticationManager
                .authenticate(new UsernamePasswordAuthenticationToken(request.getEmail(), request.getPassword()));
        var user = findByEmail(request.getEmail());
        var jwtToken = jwtService.generateToken(user);
        return AuthResponse.builder().id(user.getId()).token(jwtToken).email(user.getEmail())
                .fullName(user.getFullName())
                .role(user.getRole().name()).isVerified(user.isVerified()).kycStatus(user.getKycStatus()).build();
    }

    @Override
    public void uploadKyc(String email, MultipartFile file) {
        var user = findByEmail(email);
        // The stored name is generated: the name sent by the client is never used as a path.
        String storedName = UUID.randomUUID() + "." + allowedExtension(file);
        try (InputStream in = file.getInputStream()) {
            Path directory = uploadDirectory();
            Files.createDirectories(directory);
            Files.copy(in, directory.resolve(storedName), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to store the uploaded file", e);
        }
        user.setKycDocumentUrl(UPLOAD_DIR + "/" + storedName);
        user.setKycStatus(KycStatus.PENDING.name());
        repository.save(user);
    }

    @Override
    public void updateKycUrl(String email, String kycUrl) {
        var user = findByEmail(email);
        user.setKycDocumentUrl(kycUrl);
        user.setKycStatus(KycStatus.PENDING.name());
        repository.save(user);
    }

    @Override
    public void verifyUser(Long userId, String status) {
        KycStatus kycStatus = KycStatus.parse(status);
        var user = findById(userId);
        user.setKycStatus(kycStatus.name());
        user.setVerified(kycStatus == KycStatus.VERIFIED);
        repository.save(user);
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getUserById(Long userId) {
        return UserResponse.from(findById(userId));
    }

    @Override
    @Transactional(readOnly = true)
    public Resource loadKycFile(String fileName) {
        Path directory = uploadDirectory();
        Path filePath = directory.resolve(fileName).normalize();
        // A name that climbs out of the upload directory is treated as not found.
        if (!filePath.startsWith(directory) || !Files.isRegularFile(filePath)) {
            throw new ResourceNotFoundException("File not found");
        }
        try {
            return new UrlResource(filePath.toUri());
        } catch (MalformedURLException e) {
            throw new ResourceNotFoundException("File not found");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserResponse> getAllBeneficiaries() {
        return repository.findByRole(User.Role.BENEFICIARY).stream().map(UserResponse::from).toList();
    }

    @Override
    public void deleteUser(Long userId) {
        if (!repository.existsById(userId)) {
            throw new ResourceNotFoundException("User not found");
        }
        repository.deleteById(userId);
    }

    private User findById(Long userId) {
        return repository.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private User findByEmail(String email) {
        return repository.findByEmail(email).orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private static Path uploadDirectory() {
        return Paths.get(UPLOAD_DIR).toAbsolutePath().normalize();
    }

    private static String allowedExtension(MultipartFile file) {
        String name = file.getOriginalFilename();
        String extension = name != null && name.contains(".")
                ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)
                : "";
        if (file.isEmpty() || !KYC_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("Upload a PDF, PNG, JPG or WEBP file");
        }
        return extension;
    }
}
