package com.microlift.donationservice.service;

import com.microlift.donationservice.dto.VerifyDonationRequest;
import com.microlift.donationservice.entity.Donation;
import java.util.List;

public interface DonationService {

    String createPaymentIntent(Double amount);

    Donation verifyDonation(VerifyDonationRequest request);

    List<Donation> getDonationsByDonor(Long donorId);

    List<Donation> getDonationsByCampaign(Long campaignId);
}
