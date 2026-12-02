package com.microlift.mail;

import java.math.BigDecimal;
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
 * Sends the emails about a captured donation: a receipt to the donor and a notice to the
 * beneficiary. As with account emails, sending happens after the transaction has committed
 * and on another thread, and a failed send is logged without the address.
 *
 * <p>The receipt states what was received. It is not a tax receipt and does not claim to be.
 */
@Component
public class DonationMailer {

    private static final Logger log = LoggerFactory.getLogger(DonationMailer.class);
    private static final int MAX_TITLE_LENGTH = 80;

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
        };
    }

    String body(DonationMail mail) {
        String greeting = "Hello " + (mail.fullName() == null || mail.fullName().isBlank() ? "there" : mail.fullName())
                + ",\n\n";
        return greeting + switch (mail.kind()) {
            case DONATION_RECEIPT -> "Thank you. We received your donation of " + amount(mail) + " to \"" + title(mail)
                    + "\".\n\nDonation reference: #" + mail.donationId() + "\n\n"
                    + "You can see all your donations at " + webBaseUrl + "/dashboard.\n\n"
                    + "If you did not make this donation, reply to this email at once.\n";
            case DONATION_RECEIVED -> "Your campaign \"" + title(mail) + "\" received a donation of " + amount(mail)
                    + " from " + (mail.donorName() == null ? "a donor who chose to stay anonymous" : mail.donorName())
                    + ".\n\nYou can follow your campaign at " + webBaseUrl + "/dashboard.\n";
        };
    }

    /** For example ₹500 or ₹499.50. */
    static String amount(DonationMail mail) {
        String symbol = "INR".equalsIgnoreCase(mail.currency()) ? "₹" : mail.currency() + " ";
        long minor = mail.amountMinor();
        return symbol + (minor % 100 == 0 ? String.valueOf(minor / 100) : BigDecimal.valueOf(minor, 2).toPlainString());
    }

    /** The title is written by a user: line breaks are removed so it cannot add mail headers, and it is kept short. */
    static String title(DonationMail mail) {
        String title = mail.campaignTitle() == null ? "" : mail.campaignTitle().replaceAll("[\\p{Cntrl}]+", " ").trim();
        if (title.isEmpty()) {
            return "a MicroLift campaign";
        }
        return title.length() <= MAX_TITLE_LENGTH ? title : title.substring(0, MAX_TITLE_LENGTH - 1) + "…";
    }
}
