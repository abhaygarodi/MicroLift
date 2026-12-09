package com.microlift.mail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PayoutMailerTest {

    private final PayoutMailer mailer = new PayoutMailer(null, "MicroLift <no-reply@example.com>", "https://app.example/");

    @Test
    void theBeneficiaryIsToldHowMuchWasSentAndTheBankReference() {
        PayoutMail mail = new PayoutMail("owner@example.com", "Ravi", 60_000, "INR", "Clean water", 3L, "UTR123");

        assertThat(PayoutMailer.subject(mail)).isEqualTo("₹600 from your campaign was sent to your bank account");
        assertThat(mailer.body(mail)).startsWith("Hello Ravi,")
                .contains("We transferred ₹600 raised by your campaign \"Clean water\" to your bank account.")
                .contains("Bank reference: UTR123").contains("https://app.example/dashboard.");
    }

    @Test
    void anUnknownTitleOrNameStillReadsWell() {
        PayoutMail mail = new PayoutMail("owner@example.com", null, 60_050, "INR", null, 3L, "UTR123");

        assertThat(mailer.body(mail)).startsWith("Hello there,").contains("₹600.50 raised by your campaign \"a MicroLift campaign\"");
    }

    @Test
    void theMailNeverPrintsTheAddressTheNameOrTheReference() {
        PayoutMail mail = new PayoutMail("owner@example.com", "Ravi", 60_000, "INR", "Clean water", 3L, "UTR123");

        assertThat(mail.toString()).isEqualTo("PayoutMail[payoutId=3]");
    }
}
