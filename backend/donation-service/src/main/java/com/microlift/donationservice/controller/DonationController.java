package com.microlift.donationservice.controller;

import com.microlift.donationservice.dto.DonationResponse;
import com.microlift.donationservice.dto.PaymentIntentRequest;
import com.microlift.donationservice.dto.VerifyDonationRequest;
import com.microlift.donationservice.service.DonationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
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
    @Operation(summary = "Confirm a payment and record the donation")
    public DonationResponse verifyDonation(@Valid @RequestBody VerifyDonationRequest request) {
        return DonationResponse.from(donationService.verifyDonation(request));
    }

    @GetMapping("/donor/{donorId}")
    @Operation(summary = "List the donations made by a donor")
    public List<DonationResponse> getDonationsByDonor(@PathVariable Long donorId) {
        return donationService.getDonationsByDonor(donorId).stream().map(DonationResponse::from).toList();
    }

    @GetMapping("/campaign/{campaignId}")
    @Operation(summary = "List the donations received by a campaign")
    public List<DonationResponse> getDonationsByCampaign(@PathVariable Long campaignId) {
        return donationService.getDonationsByCampaign(campaignId).stream().map(DonationResponse::from).toList();
    }
}
