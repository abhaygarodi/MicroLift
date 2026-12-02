package com.microlift.service;

import com.microlift.common.audit.AuditLog;
import com.microlift.common.error.ConflictException;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.security.CurrentUser;
import com.microlift.dto.UserResponse;
import com.microlift.entity.KycStatus;
import com.microlift.entity.User;
import com.microlift.entity.UserToken;
import com.microlift.mail.AccountMail;
import com.microlift.repository.UserRepository;
import com.microlift.security.OneTimeTokenService;
import com.microlift.security.TokenDenylist;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What administrators do to accounts: review KYC, look at KYC documents, delete users and
 * invite other administrators.
 * Every such action is written to the audit trail in the same transaction.
 */
@Service
@Transactional
public class AdminUserService {

    static final String UPLOAD_DIR = "uploads";
    static final Duration ADMIN_INVITE_LIFETIME = Duration.ofHours(24);

    private final UserRepository users;
    private final TokenDenylist denylist;
    private final AuditLog audit;
    private final PasswordEncoder passwordEncoder;
    private final OneTimeTokenService oneTimeTokens;
    private final ApplicationEventPublisher events;

    public AdminUserService(UserRepository users, TokenDenylist denylist, AuditLog audit, PasswordEncoder passwordEncoder,
            OneTimeTokenService oneTimeTokens, ApplicationEventPublisher events) {
        this.users = users;
        this.denylist = denylist;
        this.audit = audit;
        this.passwordEncoder = passwordEncoder;
        this.oneTimeTokens = oneTimeTokens;
        this.events = events;
    }

    /**
     * Creates an administrator account for someone else. The inviting administrator never
     * knows its password: the account gets a random one that is thrown away, and the new
     * administrator chooses their own from an emailed single-use link.
     */
    public UserResponse inviteAdministrator(CurrentUser admin, String fullName, String email) {
        String address = email.trim();
        if (users.existsByEmail(address)) {
            throw new ConflictException("An account with this email already exists");
        }
        User invited = new User();
        invited.setFullName(fullName.trim());
        invited.setEmail(address);
        invited.setPassword(passwordEncoder.encode(throwawayPassword()));
        invited.setRole(User.Role.ADMIN);
        invited.setVerified(true);
        invited.setKycStatus(KycStatus.VERIFIED.name());
        invited = users.save(invited);
        String token = oneTimeTokens.issue(invited.getId(), UserToken.Purpose.PASSWORD_RESET, ADMIN_INVITE_LIFETIME);
        events.publishEvent(new AccountMail(AccountMail.Kind.ADMIN_INVITE, address, invited.getFullName(), token));
        audit.record(admin, "ADMIN_INVITED", "USER", invited.getId(), null);
        return UserResponse.from(invited);
    }

    /** 256 random bits that are hashed and then forgotten. Short enough for BCrypt, which stops at 72 bytes. */
    private static String throwawayPassword() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    @Transactional(readOnly = true)
    public List<UserResponse> listAdministrators() {
        return users.findByRole(User.Role.ADMIN).stream().map(UserResponse::from).toList();
    }

    public void reviewKyc(CurrentUser admin, Long userId, String status) {
        KycStatus kycStatus = KycStatus.parse(status);
        User user = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        user.setKycStatus(kycStatus.name());
        user.setVerified(kycStatus == KycStatus.VERIFIED);
        audit.record(admin, "USER_KYC_REVIEWED", "USER", userId, kycStatus.name());
    }

    @Transactional(readOnly = true)
    public List<UserResponse> listBeneficiaries() {
        return users.findByRole(User.Role.BENEFICIARY).stream().map(UserResponse::from).toList();
    }

    public void deleteUser(CurrentUser admin, Long userId) {
        if (!users.existsById(userId)) {
            throw new ResourceNotFoundException("User not found");
        }
        users.deleteById(userId);
        // Refresh tokens go with the account (database cascade); cancel live access tokens too.
        denylist.revokeAllFor(userId);
        audit.record(admin, "USER_DELETED", "USER", userId, null);
    }

    /** Opens a stored KYC document. Looking at an identity document is itself recorded. */
    public Resource loadKycFile(CurrentUser admin, String fileName) {
        Path directory = Paths.get(UPLOAD_DIR).toAbsolutePath().normalize();
        Path filePath = directory.resolve(fileName).normalize();
        // A name that climbs out of the upload directory is treated as not found.
        if (!filePath.startsWith(directory) || !Files.isRegularFile(filePath)) {
            throw new ResourceNotFoundException("File not found");
        }
        try {
            Resource file = new UrlResource(filePath.toUri());
            audit.record(admin, "KYC_DOCUMENT_VIEWED", "KYC_FILE", filePath.getFileName(), null);
            return file;
        } catch (MalformedURLException e) {
            throw new ResourceNotFoundException("File not found");
        }
    }
}
