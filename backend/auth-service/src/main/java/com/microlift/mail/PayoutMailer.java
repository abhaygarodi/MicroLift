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
 * Tells a beneficiary that a payout was transferred to their bank account, with the bank's
 * reference so they can find it on their statement. As with the other emails, sending happens
 * after the transaction has committed and on another thread, and a failed send is logged
 * without the address.
 */
@Component
public class PayoutMailer {

    private static final Logger log = LoggerFactory.getLogger(PayoutMailer.class);

    private final JavaMailSender mailSender;
    private final String from;
    private final String webBaseUrl;

    public PayoutMailer(JavaMailSender mailSender,
            @Value("${microlift.mail.from}") String from,
            @Value("${microlift.web.base-url}") String webBaseUrl) {
        this.mailSender = mailSender;
        this.from = from;
        this.webBaseUrl = webBaseUrl.endsWith("/") ? webBaseUrl.substring(0, webBaseUrl.length() - 1) : webBaseUrl;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void send(PayoutMail mail) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(mail.toAddress());
        message.setSubject(subject(mail));
        message.setText(body(mail));
        try {
            mailSender.send(message);
        } catch (MailException e) {
            log.error("Could not send the payout email for payout {}: {}", mail.payoutId(), e.getMessage());
        }
    }

    static String subject(PayoutMail mail) {
        return MailText.amount(mail.amountMinor(), mail.currency()) + " from your campaign was sent to your bank account";
    }

    String body(PayoutMail mail) {
        return MailText.greeting(mail.fullName())
                + "We transferred " + MailText.amount(mail.amountMinor(), mail.currency()) + " raised by your campaign \""
                + MailText.title(mail.campaignTitle()) + "\" to your bank account.\n\n"
                + "Bank reference: " + MailText.oneLine(mail.bankReference()) + "\n\n"
                + "You will find this reference on your bank statement. If you cannot find the transfer, reply to"
                + " this email and quote it.\n\n"
                + "You can see your campaign's money and payouts at " + webBaseUrl + "/dashboard.\n";
    }
}
