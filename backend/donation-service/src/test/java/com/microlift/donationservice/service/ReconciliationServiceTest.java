package com.microlift.donationservice.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.donationservice.entity.Donation;
import com.microlift.donationservice.entity.ReconciliationFinding;
import com.microlift.donationservice.entity.ReconciliationFinding.Kind;
import com.microlift.donationservice.payments.PaymentGateway.GatewayPayment;
import com.microlift.donationservice.payments.PaymentGateway.PaymentState;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * When the payment provider's view of a payment contradicts a donation the ledger counts, and
 * what a run keeps of its findings.
 */
class ReconciliationServiceTest {

    @Test
    void aFloodOfDiscrepanciesDoesNotHideAComparisonThatCouldNotBeMade() {
        ReconciliationService.Report report = new ReconciliationService.Report();
        for (long id = 1; id <= ReconciliationService.MAX_STORED_FINDINGS + 100; id++) {
            report.add(new ReconciliationFinding(Kind.PROVIDER_MISMATCH, 1L, id, 100L, null, "not at the provider"));
        }

        report.failed(null, "the provider did not answer");

        assertThat(report.stored).hasSize(ReconciliationService.MAX_STORED_FINDINGS + 1);
        assertThat(report.stored.getLast().getKind()).isEqualTo(Kind.CHECK_FAILED);
        assertThat(report.stored.getLast().getDetail()).isEqualTo("the provider did not answer");
    }

    @Test
    void comparisonsThatCouldNotBeMadeAreStoredUpToTheirOwnLimit() {
        ReconciliationService.Report report = new ReconciliationService.Report();
        for (long id = 1; id <= ReconciliationService.MAX_STORED_CHECK_FAILURES + 50; id++) {
            report.failed(id, "the campaign service did not answer");
        }

        assertThat(report.stored).hasSize(ReconciliationService.MAX_STORED_CHECK_FAILURES);
    }

    private final Donation donation = Donation.builder().id(7L).amountMinor(25_000).currency("INR")
            .status(Donation.Status.CAPTURED).gatewayOrderId("order_1").gatewayPaymentId("pay_1").build();

    @Test
    void aCapturedPaymentOfTheSameAmountAgrees() {
        assertThat(ReconciliationService.disagreement(donation, Optional.of(payment(25_000, PaymentState.CAPTURED, 0))))
                .isEmpty();
    }

    @Test
    void aPaymentTheProviderDoesNotHaveDisagrees() {
        assertThat(ReconciliationService.disagreement(donation, Optional.empty())).get().asString()
                .contains("has no payment pay_1");
    }

    @Test
    void aPaymentThatWasRefundedOrNeverCapturedDisagrees() {
        assertThat(ReconciliationService.disagreement(donation, Optional.of(payment(25_000, PaymentState.REFUNDED, 25_000))))
                .get().asString().contains("REFUNDED").contains("refund notification may have been missed");
        assertThat(ReconciliationService.disagreement(donation, Optional.of(payment(25_000, PaymentState.AUTHORIZED, 0))))
                .get().asString().contains("AUTHORIZED");
        assertThat(ReconciliationService.disagreement(donation, Optional.of(payment(25_000, PaymentState.FAILED, 0))))
                .get().asString().contains("FAILED");
    }

    @Test
    void aDifferentAmountOrCurrencyDisagrees() {
        assertThat(ReconciliationService.disagreement(donation, Optional.of(payment(24_000, PaymentState.CAPTURED, 0))))
                .get().asString().contains("took 24000 INR").contains("ledger says 25000 INR");
        GatewayPayment dollars = new GatewayPayment("pay_1", "order_1", 25_000, "USD", PaymentState.CAPTURED, "card", 0, 0, 0);
        assertThat(ReconciliationService.disagreement(donation, Optional.of(dollars))).isPresent();
    }

    @Test
    void aPartRefundTheLedgerDoesNotKnowAboutDisagrees() {
        assertThat(ReconciliationService.disagreement(donation, Optional.of(payment(25_000, PaymentState.CAPTURED, 5_000))))
                .get().asString().contains("refunded 5000 paise");
    }

    @Test
    void aPaymentFiledUnderAnotherOrderDisagrees() {
        GatewayPayment elsewhere = new GatewayPayment("pay_1", "order_2", 25_000, "INR", PaymentState.CAPTURED, "upi", 0, 0, 0);

        assertThat(ReconciliationService.disagreement(donation, Optional.of(elsewhere))).get().asString()
                .contains("order_2");
    }

    private static GatewayPayment payment(long amountMinor, PaymentState state, long refundedMinor) {
        return new GatewayPayment("pay_1", "order_1", amountMinor, "INR", state, "upi", 0, 0, refundedMinor);
    }
}
