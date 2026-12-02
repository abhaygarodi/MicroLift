package com.microlift.support;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;

/**
 * For tests about emails: the service sends real emails to a mail catcher, and these
 * helpers read them back the way a person would open their inbox.
 */
public abstract class MailIntegrationTestBase extends IntegrationTestBase {

    @Autowired
    @Qualifier("mailpit")
    private GenericContainer<?> mailpit;

    /** Emails are sent after the request has been answered, so the test waits for them. */
    protected String waitForMail(String to, String subjectStart) {
        Instant deadline = Instant.now().plusSeconds(20);
        while (Instant.now().isBefore(deadline)) {
            for (Map<String, Object> mail : mailsTo(to)) {
                if (String.valueOf(mail.get("Subject")).startsWith(subjectStart)) {
                    return textOf(mail);
                }
            }
            pause(Duration.ofMillis(250));
        }
        throw new AssertionError("No email '" + subjectStart + "' arrived for " + to);
    }

    /** Every email in the catcher addressed to someone, newest first, as the catcher's summaries. */
    @SuppressWarnings("unchecked")
    protected List<Map<String, Object>> mailsTo(String to) {
        Map<String, Object> found = mailpit().get().uri("/api/v1/search?query={query}", "to:" + to)
                .retrieve().body(Map.class);
        return found == null || found.get("messages") == null ? List.of() : (List<Map<String, Object>>) found.get("messages");
    }

    @SuppressWarnings("unchecked")
    protected String textOf(Map<String, Object> mail) {
        Map<String, Object> full = mailpit().get().uri("/api/v1/message/{id}", mail.get("ID")).retrieve().body(Map.class);
        return String.valueOf(full.get("Text"));
    }

    private RestClient mailpit() {
        return RestClient.create("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(MySqlContainerConfig.MAILPIT_HTTP));
    }

    protected static void pause(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
