package com.microlift.donationservice.controller;

import com.microlift.common.security.CurrentUser;
import com.microlift.donationservice.dto.CheckoutResponse;
import com.microlift.donationservice.dto.DonationRequests;
import com.microlift.donationservice.dto.DonationResponse;
import com.microlift.donationservice.entity.Donation;
import com.microlift.donationservice.payments.FakePaymentGateway;
import com.microlift.donationservice.payments.PaymentGateway;
import com.microlift.donationservice.service.DonationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/donations")
@Tag(name = "Donations", description = "Paying a donation and donation history")
public class DonationController {

    private final DonationService donations;
    private final PaymentGateway gateway;

    public DonationController(DonationService donations, PaymentGateway gateway) {
        this.donations = donations;
        this.gateway = gateway;
    }

    @PostMapping("/orders")
    @Operation(summary = "Start a donation: creates an order at the payment provider for the browser to pay",
            description = "Send an Idempotency-Key header to make a retried request return the same order.")
    public CheckoutResponse start(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody DonationRequests.Start request) {
        return donations.start(CurrentUser.from(jwt), request, idempotencyKey);
    }

    @PostMapping("/confirm")
    @Operation(summary = "Confirm a donation with what the provider's checkout returned",
            description = "The provider is asked directly whether the money was taken. 402 if it was not.")
    public DonationResponse confirm(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody DonationRequests.Confirm request) {
        return received(donations.confirm(CurrentUser.from(jwt), request));
    }

    @GetMapping("/donor/{donorId}")
    @Operation(summary = "List your own donations (administrators: any donor)")
    public List<DonationResponse> getDonationsByDonor(@AuthenticationPrincipal Jwt jwt, @PathVariable Long donorId) {
        CurrentUser.from(jwt).requireSelfOrAdmin(donorId);
        return donations.byDonor(donorId).stream().map(DonationResponse::from).toList();
    }

    @GetMapping("/campaign/{campaignId}")
    @Operation(summary = "List the donations a campaign received; anonymous donors stay hidden")
    public List<DonationResponse> getDonationsByCampaign(@AuthenticationPrincipal Jwt jwt,
            @PathVariable Long campaignId) {
        CurrentUser caller = CurrentUser.from(jwt);
        return donations.receivedByCampaign(campaignId).stream()
                .map(donation -> DonationResponse.visibleTo(caller, donation)).toList();
    }

    // ---- Local development only: works with the stand-in provider and answers 410 otherwise ----

    @PostMapping("/fake-checkout")
    @Operation(summary = "Local development: pay an order at the stand-in provider", deprecated = true)
    public FakePaymentGateway.CheckoutResult fakeCheckout(@Valid @RequestBody DonationRequests.FakeCheckout request) {
        return standIn().pay(request.orderId());
    }

    /** A donation that was not captured is answered with 402, so a client cannot mistake it for success. */
    private static DonationResponse received(Donation donation) {
        if (donation.getStatus() != Donation.Status.CAPTURED) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
                    donation.getStatus() == Donation.Status.FAILED ? "The payment failed" : "The payment is not completed yet");
        }
        return DonationResponse.from(donation);
    }

    private FakePaymentGateway standIn() {
        if (gateway instanceof FakePaymentGateway standIn) {
            return standIn;
        }
        throw new ResponseStatusException(HttpStatus.GONE,
                "This endpoint is not available. Use /api/v1/donations/orders and /api/v1/donations/confirm.");
    }
}
