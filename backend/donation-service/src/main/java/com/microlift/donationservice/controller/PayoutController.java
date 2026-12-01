package com.microlift.donationservice.controller;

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

    public PayoutController(PayoutService payoutService) {
        this.payoutService = payoutService;
    }

    @PostMapping("/request")
    @Operation(summary = "Request a payout for a beneficiary (administrators)")
    public PayoutResponse requestPayout(
            @RequestParam @Positive(message = "Beneficiary is not valid") Long beneficiaryId,
            @RequestParam @Positive(message = "Amount must be greater than zero") Double amount) {
        return PayoutResponse.from(payoutService.createPayoutRequest(beneficiaryId, amount));
    }

    @PutMapping("/{id}/approve")
    @Operation(summary = "Approve a pending payout (administrators)")
    public PayoutResponse approvePayout(@PathVariable Long id) {
        return PayoutResponse.from(payoutService.approvePayout(id));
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
