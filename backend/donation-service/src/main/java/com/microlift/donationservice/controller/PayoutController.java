package com.microlift.donationservice.controller;

import com.microlift.common.money.Paise;
import com.microlift.common.security.CurrentUser;
import com.microlift.donationservice.dto.CampaignFunds;
import com.microlift.donationservice.dto.PayoutRequests;
import com.microlift.donationservice.dto.PayoutResponse;
import com.microlift.donationservice.service.PayoutService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payouts")
@Tag(name = "Payouts", description = "Paying a campaign's money out to its beneficiary")
public class PayoutController {

    private final PayoutService payouts;

    public PayoutController(PayoutService payouts) {
        this.payouts = payouts;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Request a payout of a campaign's money (administrators)",
            description = "The amount is in paise and is set aside at once. 409 if the campaign does not have it.")
    public PayoutResponse request(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PayoutRequests.Create request) {
        CurrentUser admin = CurrentUser.from(jwt);
        return PayoutResponse.visibleTo(admin, payouts.request(admin, request.campaignId(), request.amountMinor(), null));
    }

    @PostMapping("/request")
    @Operation(summary = "Request a payout, amount in rupees (current web app; use POST /api/payouts)", deprecated = true)
    public PayoutResponse legacyRequest(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @Positive(message = "Campaign is not valid") Long campaignId,
            @RequestParam(required = false) @Positive(message = "Beneficiary is not valid") Long beneficiaryId,
            @RequestParam @Positive(message = "Amount must be greater than zero") Double amount) {
        if (campaignId == null) {
            throw new IllegalArgumentException("Choose the campaign this payout is for");
        }
        CurrentUser admin = CurrentUser.from(jwt);
        return PayoutResponse.visibleTo(admin,
                payouts.request(admin, campaignId, Paise.fromRupees(amount), beneficiaryId));
    }

    @PutMapping("/{id}/approve")
    @Operation(summary = "Approve a pending payout (a second administrator)",
            description = "409 for the administrator who requested it, and if the money is no longer there.")
    public PayoutResponse approve(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser admin = CurrentUser.from(jwt);
        return PayoutResponse.visibleTo(admin, payouts.approve(admin, id));
    }

    @PutMapping("/{id}/paid")
    @Operation(summary = "Record the bank transfer of an approved payout (administrators)")
    public PayoutResponse markPaid(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody PayoutRequests.MarkPaid request) {
        CurrentUser admin = CurrentUser.from(jwt);
        return PayoutResponse.visibleTo(admin, payouts.markPaid(admin, id, request.bankReference()));
    }

    @PutMapping("/{id}/reject")
    @Operation(summary = "Reject or withdraw a payout that has not been paid (administrators)")
    public PayoutResponse reject(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody PayoutRequests.Reject request) {
        CurrentUser admin = CurrentUser.from(jwt);
        return PayoutResponse.visibleTo(admin, payouts.reject(admin, id, request.reason()));
    }

    @GetMapping("/beneficiary/{beneficiaryId}")
    @Operation(summary = "List your own payouts (administrators: any beneficiary)")
    public List<PayoutResponse> byBeneficiary(@AuthenticationPrincipal Jwt jwt, @PathVariable Long beneficiaryId) {
        CurrentUser caller = CurrentUser.from(jwt);
        caller.requireSelfOrAdmin(beneficiaryId);
        return payouts.byBeneficiary(beneficiaryId).stream().map(p -> PayoutResponse.visibleTo(caller, p)).toList();
    }

    @GetMapping
    @Operation(summary = "List all payouts, newest first (administrators)")
    public List<PayoutResponse> all(@AuthenticationPrincipal Jwt jwt) {
        CurrentUser caller = CurrentUser.from(jwt);
        return payouts.all().stream().map(p -> PayoutResponse.visibleTo(caller, p)).toList();
    }

    @GetMapping("/campaign/{campaignId}/funds")
    @Operation(summary = "Where a campaign's money stands: received, fees, paid out, set aside, available",
            description = "For the campaign's beneficiary and administrators.")
    public CampaignFunds funds(@AuthenticationPrincipal Jwt jwt, @PathVariable Long campaignId) {
        return payouts.funds(CurrentUser.from(jwt), campaignId);
    }
}
