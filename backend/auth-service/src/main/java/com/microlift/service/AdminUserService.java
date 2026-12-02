package com.microlift.service;

import com.microlift.common.audit.AuditLog;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.security.CurrentUser;
import com.microlift.dto.UserResponse;
import com.microlift.entity.KycStatus;
import com.microlift.entity.User;
import com.microlift.repository.UserRepository;
import com.microlift.security.TokenDenylist;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What administrators do to accounts: review KYC, look at KYC documents, delete users.
 * Every such action is written to the audit trail in the same transaction.
 */
@Service
@Transactional
public class AdminUserService {

    static final String UPLOAD_DIR = "uploads";

    private final UserRepository users;
    private final TokenDenylist denylist;
    private final AuditLog audit;

    public AdminUserService(UserRepository users, TokenDenylist denylist, AuditLog audit) {
        this.users = users;
        this.denylist = denylist;
        this.audit = audit;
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
