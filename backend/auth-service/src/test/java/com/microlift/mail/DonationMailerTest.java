package com.microlift.mail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DonationMailerTest {

    @Test
    void amountsAreWrittenInRupeesWithPaiseOnlyWhenThereAreAny() {
        assertThat(DonationMailer.amount(mail(50_000, "INR", "x"))).isEqualTo("₹500");
        assertThat(DonationMailer.amount(mail(49_950, "INR", "x"))).isEqualTo("₹499.50");
        assertThat(DonationMailer.amount(mail(1_005, "INR", "x"))).isEqualTo("₹10.05");
        assertThat(DonationMailer.amount(mail(2_500, "USD", "x"))).isEqualTo("USD 25");
    }

    @Test
    void aTitleIsMadeSafeAndShortForTheSubjectLine() {
        assertThat(DonationMailer.title(mail(1, "INR", "  School fees  "))).isEqualTo("School fees");
        assertThat(DonationMailer.title(mail(1, "INR", "Line one\r\nBcc: x@example.com\tend")))
                .isEqualTo("Line one Bcc: x@example.com end");
        assertThat(DonationMailer.title(mail(1, "INR", null))).isEqualTo("a MicroLift campaign");
        assertThat(DonationMailer.title(mail(1, "INR", " \n "))).isEqualTo("a MicroLift campaign");
        assertThat(DonationMailer.title(mail(1, "INR", "t".repeat(300)))).hasSize(80).endsWith("…");
        assertThat(DonationMailer.subject(mail(50_000, "INR", "Books\nfor all")))
                .isEqualTo("Thank you for your donation to Books for all");
    }

    @Test
    void aRefundIsConfirmedToTheDonorAndTheBeneficiaryIsToldWithoutTheDonorsName() {
        DonationMailer mailer = new DonationMailer(null, "MicroLift <no-reply@example.com>", "https://app.example/");
        DonationMail confirmation = new DonationMail(DonationMail.Kind.REFUND_CONFIRMATION, "donor@example.com", "Asha",
                25_000, "INR", "Books", 7L, null);
        DonationMail notice = new DonationMail(DonationMail.Kind.REFUND_NOTICE, "owner@example.com", "Ravi", 25_000, "INR",
                "Books", 7L, null);

        assertThat(DonationMailer.subject(confirmation)).isEqualTo("Your donation to Books was refunded");
        assertThat(mailer.body(confirmation)).startsWith("Hello Asha,\n\n")
                .contains("Your donation of ₹250 to \"Books\" was refunded in full.").contains("Donation reference: #7")
                .contains("https://app.example/dashboard.");
        assertThat(DonationMailer.subject(notice)).isEqualTo("A donation of ₹250 to your campaign was refunded");
        assertThat(mailer.body(notice)).startsWith("Hello Ravi,\n\n").contains("was refunded to the donor")
                .doesNotContain("Asha");
    }

    @Test
    void theMailNeverPrintsAnAddressOrAName() {
        assertThat(mail(1, "INR", "Books").toString()).doesNotContain("donor@example.com").doesNotContain("Asha")
                .contains("DONATION_RECEIPT");
    }

    private static DonationMail mail(long amountMinor, String currency, String title) {
        return new DonationMail(DonationMail.Kind.DONATION_RECEIPT, "donor@example.com", "Asha", amountMinor, currency,
                title, 7L, null);
    }
}
