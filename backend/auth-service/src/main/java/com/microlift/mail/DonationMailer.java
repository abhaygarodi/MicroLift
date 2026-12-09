package com.microlift.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends the emails about a donation: when it is captured, a receipt to the donor and a notice
 * to the beneficiary; when it is refunded, a confirmation to the donor and a notice to the
 * beneficiary. As with account emails, sending happens after the transaction has committed
 * and on another thread, and a failed send is logged without the address.
 *
 * <p>The receipt states what was received. It is not a tax receipt and does not claim to be.
 */
@Component
public class DonationMailer {

    private static final Logger log = LoggerFactory.getLogger(DonationMailer.class);

    private final JavaMailSender mailSender;
    private final String from;
    private final String webBaseUrl;

    public DonationMailer(JavaMailSender mailSender,
            @Value("${microlift.mail.from}") String from,
            @Value("${microlift.web.base-url}") String webBaseUrl) {
        this.mailSender = mailSender;
        this.from = from;
        this.webBaseUrl = webBaseUrl.endsWith("/") ? webBaseUrl.substring(0, webBaseUrl.length() - 1) : webBaseUrl;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void send(DonationMail mail) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(mail.toAddress());
        message.setSubject(subject(mail));
        message.setText(body(mail));
        try {
            mailSender.send(message);
        } catch (MailException e) {
            log.error("Could not send the {} email for donation {}: {}", mail.kind(), mail.donationId(), e.getMessage());
        }
    }

    static String subject(DonationMail mail) {
        return switch (mail.kind()) {
            case DONATION_RECEIPT -> "Thank you for your donation to " + title(mail);
            case DONATION_RECEIVED -> "Your campaign received a donation of " + amount(mail);
            case REFUND_CONFIRMATION -> "Your donation to " + title(mail) + " was refunded";
            case REFUND_NOTICE -> "A donation of " + amount(mail) + " to your campaign was refunded";
        };
    }

    String body(DonationMail mail) {
        return MailText.greeting(mail.fullName()) + switch (mail.kind()) {
            case DONATION_RECEIPT -> "Thank you. We received your donation of " + amount(mail) + " to \"" + title(mail)
                    + "\".\n\nDonation reference: #" + mail.donationId() + "\n\n"
                    + "You can see all your donations at " + webBaseUrl + "/dashboard.\n\n"
                    + "If you did not make this donation, reply to this email at once.\n";
            case DONATION_RECEIVED -> "Your campaign \"" + title(mail) + "\" received a donation of " + amount(mail)
                    + " from " + (mail.donorName() == null ? "a donor who chose to stay anonymous" : mail.donorName())
                    + ".\n\nYou can follow your campaign at " + webBaseUrl + "/dashboard.\n";
            case REFUND_CONFIRMATION -> "Your donation of " + amount(mail) + " to \"" + title(mail)
                    + "\" was refunded in full. The money goes back the way you paid; your bank or card provider"
                    + " decides when it shows in your account.\n\nDonation reference: #" + mail.donationId() + "\n\n"
                    + "You can see all your donations at " + webBaseUrl + "/dashboard.\n";
            case REFUND_NOTICE -> "A donation of " + amount(mail) + " to your campaign \"" + title(mail)
                    + "\" was refunded to the donor, and your campaign's total went down by the same amount.\n\n"
                    + "You can follow your campaign at " + webBaseUrl + "/dashboard.\n";
        };
    }

    /** For example ₹500 or ₹499.50. */
    static String amount(DonationMail mail) {
        return MailText.amount(mail.amountMinor(), mail.currency());
    }

    static String title(DonationMail mail) {
        return MailText.title(mail.campaignTitle());
    }
}
