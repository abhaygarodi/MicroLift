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
 * Sends account emails over SMTP: a mail catcher locally, Amazon SES in production.
 *
 * <p>Sending happens after the database transaction has committed and on another thread, so
 * a slow or failing mail server never delays or fails registration or a password reset. A
 * failed send is logged; the user can ask for the email again.
 */
@Component
public class AccountMailer {

    private static final Logger log = LoggerFactory.getLogger(AccountMailer.class);

    private final JavaMailSender mailSender;
    private final String from;
    private final String webBaseUrl;

    public AccountMailer(JavaMailSender mailSender,
            @Value("${microlift.mail.from}") String from,
            @Value("${microlift.web.base-url}") String webBaseUrl) {
        this.mailSender = mailSender;
        this.from = from;
        this.webBaseUrl = webBaseUrl.endsWith("/") ? webBaseUrl.substring(0, webBaseUrl.length() - 1) : webBaseUrl;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void send(AccountMail mail) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(mail.toAddress());
        message.setSubject(subject(mail.kind()));
        message.setText(body(mail));
        try {
            mailSender.send(message);
        } catch (MailException e) {
            // The address and the token are deliberately not logged.
            log.error("Could not send the {} email: {}", mail.kind(), e.getMessage());
        }
    }

    private static String subject(AccountMail.Kind kind) {
        return switch (kind) {
            case VERIFY_EMAIL -> "Confirm your email address for MicroLift";
            case RESET_PASSWORD -> "Reset your MicroLift password";
            case PASSWORD_CHANGED -> "Your MicroLift password was changed";
            case ADMIN_INVITE -> "You have been made a MicroLift administrator";
        };
    }

    private String body(AccountMail mail) {
        String greeting = "Hello " + (mail.fullName() == null || mail.fullName().isBlank() ? "there" : mail.fullName())
                + ",\n\n";
        return greeting + switch (mail.kind()) {
            case VERIFY_EMAIL -> "Please confirm this email address for your MicroLift account by opening this link:\n\n"
                    + webBaseUrl + "/verify-email?token=" + mail.token() + "\n\n"
                    + "The link works once and expires in 24 hours. If you did not create a MicroLift account,"
                    + " you can ignore this email.\n";
            case RESET_PASSWORD -> "We received a request to reset the password of your MicroLift account."
                    + " Open this link to choose a new one:\n\n"
                    + webBaseUrl + "/reset-password?token=" + mail.token() + "\n\n"
                    + "The link works once and expires in 30 minutes. If you did not ask for this, ignore this"
                    + " email: your password has not changed.\n";
            case PASSWORD_CHANGED -> "The password of your MicroLift account was just changed, and you were signed"
                    + " out on every device.\n\nIf this was not you, reset your password now at "
                    + webBaseUrl + "/forgot-password and contact support.\n";
            case ADMIN_INVITE -> "An administrator of MicroLift has created an administrator account for this"
                    + " email address. Open this link to choose your password:\n\n"
                    + webBaseUrl + "/reset-password?token=" + mail.token() + "\n\n"
                    + "The link works once and expires in 24 hours. Until you choose a password nobody can sign"
                    + " in to the account. If you were not expecting this, do not open the link and tell the"
                    + " MicroLift team.\n";
        };
    }
}
