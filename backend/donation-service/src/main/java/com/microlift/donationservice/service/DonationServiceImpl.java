package com.microlift.donationservice.service;

import com.microlift.donationservice.client.CampaignClient;
import com.microlift.donationservice.dto.VerifyDonationRequest;
import com.microlift.donationservice.entity.Donation;
import com.microlift.donationservice.repository.DonationRepository;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
public class DonationServiceImpl implements DonationService {

    private static final String PAYMENT_METHOD = "MOCK_PAYMENT";
    private static final String UNKNOWN_PAYMENT = "txn_mock_unknown";

    private final DonationRepository donationRepository;
    private final CampaignClient campaignClient;
    private final PaymentService paymentService;

    public DonationServiceImpl(DonationRepository donationRepository, CampaignClient campaignClient,
            PaymentService paymentService) {
        this.donationRepository = donationRepository;
        this.campaignClient = campaignClient;
        this.paymentService = paymentService;
    }

    @Override
    public String createPaymentIntent(Double amount) {
        return paymentService.initiatePayment(amount);
    }

    /**
     * Records a donation once its payment is confirmed, then adds it to the campaign total.
     * If the campaign service cannot be updated the donation is rolled back, so a donation
     * never exists without its funds being counted.
     */
    @Override
    @Transactional
    public Donation verifyDonation(VerifyDonationRequest request) {
        String paymentId = request.paymentId() == null || request.paymentId().isBlank()
                ? UNKNOWN_PAYMENT : request.paymentId();
        if (!paymentService.verifyPayment(paymentId)) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "Payment could not be verified");
        }

        Donation donation = donationRepository.save(Donation.builder()
                .amount(request.amount())
                .donorId(request.donorId())
                .campaignId(request.campaignId())
                .isAnonymous(request.anonymous())
                .paymentMethod(PAYMENT_METHOD)
                .transactionId(paymentId)
                .status(Donation.Status.SUCCESS)
                .build());

        campaignClient.addFunds(request.campaignId(), request.amount());
        return donation;
    }

    @Override
    public List<Donation> getDonationsByDonor(Long donorId) {
        return donationRepository.findByDonorId(donorId);
    }

    @Override
    public List<Donation> getDonationsByCampaign(Long campaignId) {
        return donationRepository.findByCampaignId(campaignId);
    }
}
