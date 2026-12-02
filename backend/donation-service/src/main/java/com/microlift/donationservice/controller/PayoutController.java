package com.microlift.donationservice.controller;

import com.microlift.common.audit.AuditLog;
import com.microlift.common.security.CurrentUser;
import com.microlift.donationservice.dto.PayoutResponse;
import com.microlift.donationservice.service.PayoutService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payouts")
@Tag(name = "Payouts", description = "Paying raised money out to beneficiaries")
public class PayoutController {

    private final PayoutService payoutService;
    private final AuditLog audit;

    public PayoutController(PayoutService payoutService, AuditLog audit) {
        this.payoutService = payoutService;
        this.audit = audit;
    }

    @PostMapping("/request")
    @Operation(summary = "Request a payout for a beneficiary (administrators)")
    public PayoutResponse requestPayout(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam @Positive(message = "Beneficiary is not valid") Long beneficiaryId,
            @RequestParam @Positive(message = "Amount must be greater than zero") Double amount) {
        PayoutResponse payout = PayoutResponse.from(payoutService.createPayoutRequest(beneficiaryId, amount));
        audit.record(CurrentUser.from(jwt), "PAYOUT_REQUESTED", "PAYOUT", payout.id(),
                "beneficiaryId=" + beneficiaryId + " amount=" + amount);
        return payout;
    }

    @PutMapping("/{id}/approve")
    @Operation(summary = "Approve a pending payout (administrators)")
    public PayoutResponse approvePayout(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        PayoutResponse payout = PayoutResponse.from(payoutService.approvePayout(id));
        audit.record(CurrentUser.from(jwt), "PAYOUT_APPROVED", "PAYOUT", id,
                "beneficiaryId=" + payout.beneficiaryId() + " amount=" + payout.amount());
        return payout;
    }

    @GetMapping("/beneficiary/{beneficiaryId}")
    @Operation(summary = "List your own payouts (administrators: any beneficiary)")
    public List<PayoutResponse> getPayoutsByBeneficiary(@AuthenticationPrincipal Jwt jwt,
            @PathVariable Long beneficiaryId) {
        CurrentUser.from(jwt).requireSelfOrAdmin(beneficiaryId);
        return payoutService.getPayoutsByBeneficiary(beneficiaryId).stream().map(PayoutResponse::from).toList();
    }

    @GetMapping
    @Operation(summary = "List all payouts (administrators)")
    public List<PayoutResponse> getAllPayouts() {
        return payoutService.getAllPayouts().stream().map(PayoutResponse::from).toList();
    }
}
