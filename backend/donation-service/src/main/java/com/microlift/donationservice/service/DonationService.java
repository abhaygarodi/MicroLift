package com.microlift.donationservice.service;

import com.microlift.common.error.ConflictException;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.events.DonationEvent;
import com.microlift.common.events.EventTopics;
import com.microlift.common.money.Paise;
import com.microlift.common.security.CurrentUser;
import com.microlift.donationservice.client.CampaignClient;
import com.microlift.donationservice.dto.CheckoutResponse;
import com.microlift.donationservice.dto.DonationRequests;
import com.microlift.donationservice.entity.Donation;
import com.microlift.donationservice.entity.OutboxEvent;
import com.microlift.donationservice.metrics.DonationMetrics;
import com.microlift.donationservice.payments.PaymentGateway;
import com.microlift.donationservice.payments.PaymentGateway.GatewayPayment;
import com.microlift.donationservice.payments.PaymentGateway.PaymentState;
import com.microlift.donationservice.repository.DonationRepository;
import com.microlift.donationservice.repository.OutboxEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * The donation ledger and the steps that change it.
 *
 * <p>A donation starts as an order for an amount the server has checked. It becomes
 * CAPTURED only when the payment provider itself reports the money as taken, for exactly
 * that order and amount; what the browser claims is never enough. The same payment can be
 * reported several times (the browser's confirmation, the provider's notification, retries
 * of either) and is still counted once: the row is locked while it changes, and the event
 * that tells the campaign service is written in the same transaction.
 */
@Service
public class DonationService {

    private static final Logger log = LoggerFactory.getLogger(DonationService.class);
    private static final int MAX_KEY_LENGTH = 80;
    private static final int MAX_TITLE_LENGTH = 255;

    private final DonationRepository donations;
    private final OutboxEventRepository outbox;
    private final PaymentGateway gateway;
    private final CampaignClient campaigns;
    private final ObjectMapper json;
    private final DonationMetrics metrics;
    private final long minimumMinor;
    private final long maximumMinor;

    public DonationService(DonationRepository donations, OutboxEventRepository outbox, PaymentGateway gateway,
            CampaignClient campaigns, ObjectMapper json, DonationMetrics metrics,
            @Value("${microlift.donations.minimum-minor:1000}") long minimumMinor,
            @Value("${microlift.donations.maximum-minor:50000000}") long maximumMinor) {
        this.donations = donations;
        this.outbox = outbox;
        this.gateway = gateway;
        this.campaigns = campaigns;
        this.json = json;
        this.metrics = metrics;
        this.minimumMinor = minimumMinor;
        this.maximumMinor = maximumMinor;
    }

    /**
     * Creates a pending donation and an order at the payment provider.
     *
     * @param idempotencyKey optional; a donor repeating a request with the same key gets the
     *                       same donation and order back instead of a second one
     */
    @Transactional
    public CheckoutResponse start(CurrentUser donor, DonationRequests.Start request, String idempotencyKey) {
        long amountMinor = request.amountMinor();
        if (amountMinor < minimumMinor) {
            throw new IllegalArgumentException("The smallest donation is ₹" + rupees(minimumMinor));
        }
        if (amountMinor > maximumMinor) {
            throw new IllegalArgumentException("The largest single donation is ₹" + rupees(maximumMinor));
        }
        String key = normalise(idempotencyKey);
        if (key != null) {
            Donation earlier = donations.findByDonorIdAndIdempotencyKey(donor.id(), key).orElse(null);
            if (earlier != null) {
                if (!earlier.getCampaignId().equals(request.campaignId()) || earlier.getAmountMinor() != amountMinor) {
                    throw new ConflictException("This Idempotency-Key was already used for a different donation");
                }
                return checkout(earlier);
            }
        }
        CampaignClient.DonatableCampaign campaign = campaigns.get(request.campaignId());
        if (!campaign.openForDonations()) {
            throw new ConflictException("This campaign is not accepting donations");
        }
        if (donor.is(campaign.beneficiaryId())) {
            throw new ConflictException("You cannot donate to your own campaign");
        }
        Donation donation = donations.save(Donation.builder()
                .amountMinor(amountMinor).currency(Paise.CURRENCY)
                .donorId(donor.id()).campaignId(request.campaignId()).isAnonymous(request.anonymous())
                .status(Donation.Status.PENDING).gateway(gateway.name()).idempotencyKey(key)
                .beneficiaryId(campaign.beneficiaryId()).campaignTitle(shortened(campaign.title()))
                .build());
        // If the provider cannot create the order, the exception rolls the pending row back.
        donation.setGatewayOrderId(gateway.createOrder(amountMinor, Paise.CURRENCY, "donation-" + donation.getId()).id());
        metrics.donation(DonationMetrics.DonationStep.STARTED);
        return checkout(donation);
    }

    /**
     * Handles what the provider's checkout returned to the browser. The signature shows the
     * values came from the provider; the provider is then asked directly what happened.
     */
    @Transactional
    public Donation confirm(CurrentUser donor, DonationRequests.Confirm request) {
        Donation donation = donations.findByGatewayOrderIdForUpdate(request.orderId())
                .orElseThrow(() -> new ResourceNotFoundException("Donation not found"));
        if (!donor.is(donation.getDonorId())) {
            throw new AccessDeniedException("This donation belongs to someone else.");
        }
        if (!gateway.isValidCheckoutSignature(request.orderId(), request.paymentId(), request.signature())) {
            throw new IllegalArgumentException("The payment could not be verified");
        }
        if (donation.getStatus() == Donation.Status.CAPTURED) {
            return donation;
        }
        return settle(donation, gateway.fetchPayment(request.paymentId()));
    }

    /** Applies a payment reported by the provider's notification. Unknown orders are not ours and are ignored. */
    @Transactional
    public void applyPaymentReport(GatewayPayment payment) {
        Donation donation = donations.findByGatewayOrderIdForUpdate(payment.orderId()).orElse(null);
        if (donation == null) {
            log.warn("Payment {} is for order {}, which is not a MicroLift donation", payment.id(), payment.orderId());
            return;
        }
        try {
            settle(donation, payment);
        } catch (IllegalArgumentException mismatch) {
            // Already logged as an error. Refusing the notification would only make the provider
            // send it again; the donation stays as it is until a person has looked.
            log.error("Payment report {} was not applied to donation {}", payment.id(), donation.getId());
        }
    }

    /** Marks a donation refunded once the provider has returned the whole amount to the donor. */
    @Transactional
    public void applyRefund(String paymentId, long refundedMinor) {
        Donation donation = donations.findByGatewayPaymentIdForUpdate(paymentId).orElse(null);
        if (donation == null) {
            log.warn("A refund arrived for payment {}, which is not a MicroLift donation", paymentId);
            return;
        }
        if (donation.getStatus() != Donation.Status.CAPTURED) {
            return;
        }
        if (refundedMinor != donation.getAmountMinor()) {
            // Partial refunds are not modelled: the ledger stays as it is and a person has to look.
            log.error("Partial refund of {} paise on donation {} needs manual handling", refundedMinor, donation.getId());
            return;
        }
        donation.setStatus(Donation.Status.REFUNDED);
        announce(EventTopics.DONATION_REFUNDED, donation);
        metrics.donation(DonationMetrics.DonationStep.REFUNDED);
    }

    /**
     * Settles a donation that is still PENDING from what the provider says about its order.
     * A payment that went through is captured. With no such payment the donation is closed
     * as FAILED once it is older than {@code abandonedBefore}; until then it keeps waiting,
     * because the donor may still be paying.
     *
     * @return the state of the donation afterwards, or null if there is no such donation
     */
    @Transactional
    public Donation.Status reconcilePending(Long donationId, List<GatewayPayment> paymentsOfOrder, Instant abandonedBefore) {
        Donation donation = donations.findByIdForUpdate(donationId).orElse(null);
        if (donation == null) {
            return null;
        }
        if (donation.getStatus() != Donation.Status.PENDING) {
            return donation.getStatus();
        }
        GatewayPayment paid = paymentsOfOrder.stream()
                .filter(payment -> payment.state() == PaymentState.CAPTURED).findFirst()
                .or(() -> paymentsOfOrder.stream()
                        .filter(payment -> payment.state() == PaymentState.AUTHORIZED).findFirst())
                .orElse(null);
        if (paid != null) {
            try {
                settle(donation, paid);
            } catch (IllegalArgumentException mismatch) {
                // Already logged as an error: the payment is not for this amount. A person has to look.
                return donation.getStatus();
            }
        } else if (donation.getCreatedAt().isBefore(abandonedBefore)) {
            donation.setStatus(Donation.Status.FAILED);
            donation.setFailureReason("No payment was completed for this order");
            metrics.donation(DonationMetrics.DonationStep.ABANDONED);
        }
        return donation.getStatus();
    }

    @Transactional(readOnly = true)
    public List<Donation> byDonor(Long donorId) {
        return donations.findByDonorIdOrderByCreatedAtDesc(donorId);
    }

    /** Only money actually received counts as a donation to a campaign. */
    @Transactional(readOnly = true)
    public List<Donation> receivedByCampaign(Long campaignId) {
        return donations.findByCampaignIdAndStatusOrderByCapturedAtDesc(campaignId, Donation.Status.CAPTURED);
    }

    private Donation settle(Donation donation, GatewayPayment reported) {
        if (!donation.getGatewayOrderId().equals(reported.orderId())
                || reported.amountMinor() != donation.getAmountMinor()
                || !donation.getCurrency().equalsIgnoreCase(reported.currency())) {
            log.error("Payment {} does not match donation {} (order, amount or currency differ)", reported.id(),
                    donation.getId());
            metrics.paymentMismatch();
            throw new IllegalArgumentException("The payment does not match this donation");
        }
        GatewayPayment payment = reported.state() == PaymentState.AUTHORIZED
                ? gateway.capture(reported.id(), donation.getAmountMinor(), donation.getCurrency())
                : reported;
        if (payment.state() == PaymentState.CAPTURED) {
            capture(donation, payment);
        } else if (payment.state() == PaymentState.FAILED && donation.getStatus() == Donation.Status.PENDING) {
            donation.setStatus(Donation.Status.FAILED);
            donation.setFailureReason("The payment provider reported the payment as failed");
            metrics.donation(DonationMetrics.DonationStep.FAILED);
        }
        return donation;
    }

    /** PENDING or FAILED becomes CAPTURED, once. A donation already captured or refunded is left alone. */
    private void capture(Donation donation, GatewayPayment payment) {
        if (donation.getStatus() == Donation.Status.CAPTURED || donation.getStatus() == Donation.Status.REFUNDED) {
            return;
        }
        donation.setStatus(Donation.Status.CAPTURED);
        donation.setGatewayPaymentId(payment.id());
        donation.setPaymentMethod(payment.method());
        donation.setFeeMinor(payment.feeMinor());
        donation.setTaxMinor(payment.taxMinor());
        donation.setCapturedAt(Instant.now());
        donation.setFailureReason(null);
        announce(EventTopics.DONATION_CAPTURED, donation);
        metrics.donation(DonationMetrics.DonationStep.CAPTURED);
    }

    /** Writes the event in the transaction that changed the donation; the publisher sends it afterwards. */
    private void announce(String type, Donation donation) {
        Instant now = Instant.now();
        DonationEvent event = new DonationEvent(UUID.randomUUID().toString(), type, now, donation.getId(),
                donation.getCampaignId(), donation.getAmountMinor(), donation.getCurrency(), donation.getDonorId(),
                donation.getBeneficiaryId(), donation.getCampaignTitle(), donation.isAnonymous());
        outbox.save(new OutboxEvent(event.eventId(), type, json.writeValueAsString(event), now));
    }

    private CheckoutResponse checkout(Donation donation) {
        return new CheckoutResponse(donation.getId(), donation.getGatewayOrderId(), donation.getAmountMinor(),
                donation.getCurrency(), gateway.name(), gateway.publicKeyId());
    }

    private static String normalise(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return null;
        }
        String key = idempotencyKey.trim();
        if (key.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException("Idempotency-Key is too long");
        }
        return key;
    }

    private static String shortened(String title) {
        return title == null || title.length() <= MAX_TITLE_LENGTH ? title : title.substring(0, MAX_TITLE_LENGTH);
    }

    private static String rupees(long minor) {
        return minor % 100 == 0 ? String.valueOf(minor / 100) : String.valueOf(Paise.toRupees(minor));
    }
}
