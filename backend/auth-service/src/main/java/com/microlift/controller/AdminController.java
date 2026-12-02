package com.microlift.controller;

import com.microlift.common.security.CurrentUser;
import com.microlift.dto.AccountRequests;
import com.microlift.dto.AuditEventResponse;
import com.microlift.dto.UserResponse;
import com.microlift.repository.AuditEventRepository;
import com.microlift.service.AdminUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Administration", description = "User management and the audit trail, for administrators")
public class AdminController {

    private final AdminUserService adminUserService;
    private final AuditEventRepository auditEvents;

    public AdminController(AdminUserService adminUserService, AuditEventRepository auditEvents) {
        this.adminUserService = adminUserService;
        this.auditEvents = auditEvents;
    }

    @GetMapping("/beneficiaries")
    @Operation(summary = "List beneficiaries")
    public List<UserResponse> getBeneficiaries() {
        return adminUserService.listBeneficiaries();
    }

    @GetMapping("/administrators")
    @Operation(summary = "List administrators")
    public List<UserResponse> getAdministrators() {
        return adminUserService.listAdministrators();
    }

    @PostMapping("/administrators")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Invite another administrator",
            description = "Creates the account and emails a single-use link, valid 24 hours, to choose a password.")
    public UserResponse inviteAdministrator(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody AccountRequests.InviteAdministrator request) {
        return adminUserService.inviteAdministrator(CurrentUser.from(jwt), request.fullName(), request.email());
    }

    @DeleteMapping("/users/{userId}")
    @Operation(summary = "Delete a user; ends their sessions")
    public void deleteUser(@AuthenticationPrincipal Jwt jwt, @PathVariable Long userId) {
        adminUserService.deleteUser(CurrentUser.from(jwt), userId);
    }

    @GetMapping("/audit")
    @Operation(summary = "Read what administrators did to accounts, newest first")
    public Map<String, Object> getAuditTrail(
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "Page cannot be negative") int page,
            @RequestParam(defaultValue = "50") @Min(value = 1, message = "Size must be at least 1")
            @Max(value = 200, message = "Size cannot be more than 200") int size) {
        Page<AuditEventResponse> events = auditEvents.findAllByOrderByOccurredAtDescIdDesc(PageRequest.of(page, size))
                .map(AuditEventResponse::from);
        return Map.of("items", events.getContent(), "page", events.getNumber(), "size", events.getSize(),
                "totalItems", events.getTotalElements(), "totalPages", events.getTotalPages());
    }
}
