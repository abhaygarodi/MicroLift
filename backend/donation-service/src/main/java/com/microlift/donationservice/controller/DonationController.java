package com.microlift.donationservice.controller;

import com.microlift.common.security.CurrentUser;
import com.microlift.donationservice.dto.DonationResponse;
import com.microlift.donationservice.dto.PaymentIntentRequest;
import com.microlift.donationservice.dto.VerifyDonationRequest;
import com.microlift.donationservice.service.DonationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/donations")
@Tag(name = "Donations", description = "Payments and donation history")
public class DonationController {

    private final DonationService donationService;

    public DonationController(DonationService donationService) {
        this.donationService = donationService;
    }

    @PostMapping("/create-payment-intent")
    @Operation(summary = "Start a payment and receive its reference")
    public Map<String, Object> createPaymentIntent(@Valid @RequestBody PaymentIntentRequest request) {
        return Map.of("clientSecret", donationService.createPaymentIntent(request.amount()));
    }

    @PostMapping("/verify")
    @Operation(summary = "Confirm a payment and record the donation as your own")
    public DonationResponse verifyDonation(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody VerifyDonationRequest request) {
        // A donation is always recorded for the caller, never for someone named in the request.
        if (!CurrentUser.from(jwt).is(request.donorId())) {
            throw new AccessDeniedException("A donation can only be recorded for yourself.");
        }
        return DonationResponse.from(donationService.verifyDonation(request));
    }

    @GetMapping("/donor/{donorId}")
    @Operation(summary = "List your own donations (administrators: any donor)")
    public List<DonationResponse> getDonationsByDonor(@AuthenticationPrincipal Jwt jwt, @PathVariable Long donorId) {
        CurrentUser.from(jwt).requireSelfOrAdmin(donorId);
        return donationService.getDonationsByDonor(donorId).stream().map(DonationResponse::from).toList();
    }

    @GetMapping("/campaign/{campaignId}")
    @Operation(summary = "List the donations a campaign received; anonymous donors stay hidden")
    public List<DonationResponse> getDonationsByCampaign(@AuthenticationPrincipal Jwt jwt,
            @PathVariable Long campaignId) {
        CurrentUser caller = CurrentUser.from(jwt);
        return donationService.getDonationsByCampaign(campaignId).stream()
                .map(donation -> DonationResponse.visibleTo(caller, donation)).toList();
    }
}
