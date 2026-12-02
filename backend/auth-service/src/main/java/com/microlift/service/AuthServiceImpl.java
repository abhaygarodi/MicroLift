package com.microlift.service;

import com.microlift.common.error.ConflictException;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.security.CurrentUser;
import com.microlift.dto.AuthResponse;
import com.microlift.dto.LoginRequest;
import com.microlift.dto.RegisterRequest;
import com.microlift.dto.UserResponse;
import com.microlift.entity.KycStatus;
import com.microlift.entity.User;
import com.microlift.repository.UserRepository;
import com.microlift.security.InvalidRefreshTokenException;
import com.microlift.security.LoginAttemptService;
import com.microlift.security.RefreshTokenService;
import com.microlift.security.TokenDenylist;
import com.microlift.security.TokenService;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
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
    private final TokenService tokenService;
    private final RefreshTokenService refreshTokens;
    private final TokenDenylist denylist;
    private final LoginAttemptService loginAttempts;
    /** Compared against when the email is unknown, so both failures take the same time. */
    private final String unknownUserHash;

    public AuthServiceImpl(UserRepository repository, PasswordEncoder passwordEncoder, TokenService tokenService,
            RefreshTokenService refreshTokens, TokenDenylist denylist, LoginAttemptService loginAttempts) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.refreshTokens = refreshTokens;
        this.denylist = denylist;
        this.loginAttempts = loginAttempts;
        this.unknownUserHash = passwordEncoder.encode(UUID.randomUUID().toString());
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
        User user = repository.save(User.builder().fullName(request.getFullName()).email(request.getEmail())
                .password(passwordEncoder.encode(request.getPassword())).phoneNumber(request.getPhoneNumber())
                .role(role).build());
        return signedIn(user);
    }

    @Override
    public AuthResponse authenticate(LoginRequest request) {
        loginAttempts.requireNotLocked(request.getEmail());
        User user = repository.findByEmail(request.getEmail()).orElse(null);
        String storedHash = user == null ? unknownUserHash : user.getPassword();
        boolean passwordMatches = passwordEncoder.matches(request.getPassword(), storedHash);
        if (user == null || !passwordMatches) {
            // One answer for both cases, so a caller cannot learn which emails have accounts.
            loginAttempts.recordFailure(request.getEmail());
            throw new BadCredentialsException("Invalid email or password");
        }
        loginAttempts.recordSuccess(request.getEmail());
        return signedIn(user);
    }

    @Override
    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public AuthResponse refresh(String refreshToken) {
        RefreshTokenService.Rotation rotation = refreshTokens.rotate(refreshToken);
        // The account may have been deleted since the token was issued.
        User user = repository.findById(rotation.userId())
                .orElseThrow(() -> new InvalidRefreshTokenException("The refresh token is not valid"));
        return response(user, rotation.newRefreshToken());
    }

    @Override
    public void logout(String accessTokenId, Instant accessTokenExpiresAt, String refreshToken) {
        denylist.revoke(accessTokenId, accessTokenExpiresAt);
        if (refreshToken != null && !refreshToken.isBlank()) {
            refreshTokens.revokeFamilyOf(refreshToken);
        }
    }

    @Override
    public void uploadKyc(CurrentUser caller, String email, MultipartFile file) {
        User user = accountOwnedBy(caller, email);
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
        user.setVerified(false);
        repository.save(user);
    }

    @Override
    public void updateKycUrl(CurrentUser caller, String email, String kycUrl) {
        User user = accountOwnedBy(caller, email);
        user.setKycDocumentUrl(kycUrl);
        user.setKycStatus(KycStatus.PENDING.name());
        // A new document has not been reviewed yet, whatever the old one was.
        user.setVerified(false);
        repository.save(user);
    }

    @Override
    public void verifyUser(Long userId, String status) {
        KycStatus kycStatus = KycStatus.parse(status);
        User user = findById(userId);
        user.setKycStatus(kycStatus.name());
        user.setVerified(kycStatus == KycStatus.VERIFIED);
        repository.save(user);
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getUser(CurrentUser caller, Long userId) {
        User user = findById(userId);
        return caller.isAdmin() || caller.is(userId) ? UserResponse.from(user) : UserResponse.publicView(user);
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
        // Refresh tokens go with the account (database cascade); cancel live access tokens too.
        denylist.revokeAllFor(userId);
    }

    /** A fresh login: a new access token and the first refresh token of a new session. */
    private AuthResponse signedIn(User user) {
        return response(user, refreshTokens.issue(user.getId()));
    }

    private AuthResponse response(User user, String refreshToken) {
        TokenService.IssuedToken token = tokenService.issue(user);
        return AuthResponse.builder().id(user.getId()).token(token.value()).expiresIn(token.expiresInSeconds())
                .refreshToken(refreshToken).refreshExpiresIn(refreshTokens.lifetimeSeconds())
                .email(user.getEmail()).fullName(user.getFullName())
                .role(user.getRole().name()).isVerified(user.isVerified()).kycStatus(user.getKycStatus()).build();
    }

    /**
     * Finds the account a KYC request is about. Administrators may name any account. Anyone
     * else may only name their own, and gets the same refusal whether or not the other
     * email exists.
     */
    private User accountOwnedBy(CurrentUser caller, String email) {
        if (caller.isAdmin()) {
            return repository.findByEmail(email).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        }
        User own = findById(caller.id());
        if (email == null || !own.getEmail().equalsIgnoreCase(email.trim())) {
            throw new AccessDeniedException("You can only change your own KYC documents.");
        }
        return own;
    }

    private User findById(Long userId) {
        return repository.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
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
