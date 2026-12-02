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
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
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
@RequestMapping("/api/donations")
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

    // ---- Local development only: these work with the stand-in provider and answer 410 otherwise ----

    @PostMapping("/fake-checkout")
    @Operation(summary = "Local development: pay an order at the stand-in provider", deprecated = true)
    public FakePaymentGateway.CheckoutResult fakeCheckout(@Valid @RequestBody DonationRequests.FakeCheckout request) {
        return standIn().pay(request.orderId());
    }

    @PostMapping("/create-payment-intent")
    @Operation(summary = "Mock payment step of the current web app (stand-in provider only)", deprecated = true)
    public Map<String, Object> legacyPaymentIntent(@Valid @RequestBody DonationRequests.LegacyPaymentIntent request) {
        standIn();
        return Map.of("clientSecret", "legacy_" + UUID.randomUUID());
    }

    @PostMapping("/verify")
    @Operation(summary = "Mock confirmation step of the current web app (stand-in provider only)", deprecated = true)
    public DonationResponse legacyVerify(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody DonationRequests.LegacyVerify request) {
        FakePaymentGateway standIn = standIn();
        CurrentUser donor = CurrentUser.from(jwt);
        // A donation is always recorded for the caller, never for someone named in the request.
        if (!donor.is(request.donorId())) {
            throw new AccessDeniedException("A donation can only be recorded for yourself.");
        }
        CheckoutResponse order = donations.start(donor,
                new DonationRequests.Start(request.campaignId(), null, request.amount(), request.anonymous()), null);
        FakePaymentGateway.CheckoutResult paid = standIn.pay(order.orderId());
        return received(donations.confirm(donor,
                new DonationRequests.Confirm(paid.orderId(), paid.paymentId(), paid.signature())));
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
                "This endpoint is not available. Use /api/donations/orders and /api/donations/confirm.");
    }
}
