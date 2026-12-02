package com.microlift.donationservice.service;

import com.microlift.donationservice.entity.Donation;
import com.microlift.donationservice.payments.PaymentGateway;
import com.microlift.donationservice.payments.PaymentGateway.GatewayPayment;
import com.microlift.donationservice.repository.DonationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Settles donations that stayed PENDING.
 *
 * <p>Normally a donation is captured by the browser's confirmation or by the provider's
 * notification. Both can be lost: the donor closes the tab after paying, and a
 * notification can fail to arrive. So for every order that has waited a while, this job
 * asks the provider what happened to it. Money that was taken is captured exactly as the
 * other two paths would capture it; an order nobody paid is closed as FAILED after a longer
 * wait (a payment that still arrives later captures it all the same).
 *
 * <p>Several instances may run this at once: each donation is settled under its row lock,
 * and settling is idempotent.
 */
@Component
public class PendingDonationReconciler {

    private static final Logger log = LoggerFactory.getLogger(PendingDonationReconciler.class);

    private final DonationRepository donations;
    private final DonationService service;
    private final PaymentGateway gateway;
    private final Duration settleAfter;
    private final Duration abandonAfter;
    private final int batchSize;

    public PendingDonationReconciler(DonationRepository donations, DonationService service, PaymentGateway gateway,
            @Value("${microlift.payments.reconcile.settle-after:15m}") Duration settleAfter,
            @Value("${microlift.payments.reconcile.abandon-after:1h}") Duration abandonAfter,
            @Value("${microlift.payments.reconcile.batch-size:200}") int batchSize) {
        this.donations = donations;
        this.service = service;
        this.gateway = gateway;
        this.settleAfter = settleAfter;
        this.abandonAfter = abandonAfter;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${microlift.payments.reconcile.interval-ms:300000}",
            initialDelayString = "${microlift.payments.reconcile.interval-ms:300000}")
    public void run() {
        Instant now = Instant.now();
        List<Donation> waiting = donations.findByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(
                Donation.Status.PENDING, now.minus(settleAfter), Limit.of(batchSize));
        int captured = 0;
        int closed = 0;
        for (Donation donation : waiting) {
            if (donation.getGatewayOrderId() == null) {
                continue;
            }
            try {
                List<GatewayPayment> payments = gateway.paymentsOfOrder(donation.getGatewayOrderId());
                Donation.Status result = service.reconcilePending(donation.getId(), payments, now.minus(abandonAfter));
                captured += result == Donation.Status.CAPTURED ? 1 : 0;
                closed += result == Donation.Status.FAILED ? 1 : 0;
            } catch (RuntimeException e) {
                // One order the provider cannot answer for must not stop the others; it is tried again next time.
                log.warn("Could not settle pending donation {}: {}", donation.getId(), e.getMessage());
            }
        }
        if (captured > 0 || closed > 0) {
            log.info("Pending donations settled: {} captured, {} closed as unpaid, {} looked at", captured, closed,
                    waiting.size());
        }
    }
}
