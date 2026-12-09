package com.microlift;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.entity.User;
import com.microlift.support.MailIntegrationTestBase;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Email verification and password reset, end to end: the service sends real emails to a
 * mail catcher and the test follows the links in them, as a user would.
 */
class AccountEmailIT extends MailIntegrationTestBase {

    private static final Pattern LINK_TOKEN = Pattern.compile("token=([A-Za-z0-9_-]{20,})");

    @Test
    void aNewUserConfirmsTheirAddressThroughTheEmailedLink() {
        String email = "verify-me@example.com";
        Map<String, Object> registered = register(email).getBody();
        assertThat(registered).containsEntry("emailVerified", false);

        String mail = waitForMail(email, "Confirm your email address");
        assertThat(mail).contains("https://app.microlift.example/verify-email?token=").contains("Hello Test Person");
        String token = tokenIn(mail);

        assertThat(post("/api/v1/auth/verify-email", Map.of("token", token), null).getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(login(email, PASSWORD).getBody()).containsEntry("emailVerified", true);
        // The link works once.
        ResponseEntity<Map<String, Object>> again = post("/api/v1/auth/verify-email", Map.of("token", token), null);
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat((String) again.getBody().get("detail")).contains("not valid or has expired");
    }

    @Test
    void aMadeUpOrIncompleteLinkIsRefused() {
        assertThat(post("/api/v1/auth/verify-email", Map.of("token", "not-a-real-token-at-all-0000"), null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/v1/auth/verify-email", Map.of("token", ""), null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/v1/auth/reset-password",
                Map.of("token", "not-a-real-token-at-all-0000", "newPassword", "Another-pass-1"), null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void aConfirmationLinkCannotBeUsedToResetAPassword() {
        String email = "wrong-kind@example.com";
        register(email);
        String verificationToken = tokenIn(waitForMail(email, "Confirm your email address"));

        ResponseEntity<Map<String, Object>> response = post("/api/v1/auth/reset-password",
                Map.of("token", verificationToken, "newPassword", "Hijacked-pass-1"), null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(login(email, PASSWORD).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void aSignedInUserCanAskForTheConfirmationEmailAgainAndOnlyTheNewestLinkWorks() {
        String email = "resend@example.com";
        String accessToken = (String) register(email).getBody().get("token");
        String firstToken = tokenIn(waitForMail(email, "Confirm your email address"));

        assertThat(post("/api/v1/auth/resend-verification", null, accessToken).getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        String secondToken = waitForNewToken(email, "Confirm your email address", firstToken);

        assertThat(post("/api/v1/auth/verify-email", Map.of("token", firstToken), null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/v1/auth/verify-email", Map.of("token", secondToken), null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(post("/api/v1/auth/resend-verification", null, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void aForgottenPasswordIsResetThroughTheEmailedLinkAndEveryDeviceIsSignedOut() {
        String email = "forgot@example.com";
        Map<String, Object> session = register(email).getBody();
        String oldRefreshToken = (String) session.get("refreshToken");

        assertThat(post("/api/v1/auth/forgot-password", Map.of("email", email), null).getStatusCode())
                .isEqualTo(HttpStatus.ACCEPTED);
        String mail = waitForMail(email, "Reset your MicroLift password");
        assertThat(mail).contains("https://app.microlift.example/reset-password?token=").contains("30 minutes");
        String token = tokenIn(mail);

        assertThat(post("/api/v1/auth/reset-password", Map.of("token", token, "newPassword", "short"), null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/v1/auth/reset-password", Map.of("token", token, "newPassword", "Brand-new-pass-7"), null)
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(login(email, PASSWORD).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(login(email, "Brand-new-pass-7").getBody()).containsEntry("emailVerified", true);
        assertThat(post("/api/v1/auth/refresh", Map.of("refreshToken", oldRefreshToken), null).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(post("/api/v1/auth/reset-password", Map.of("token", token, "newPassword", "Yet-another-pass-8"), null)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(waitForMail(email, "Your MicroLift password was changed")).contains("signed out on every device");
    }

    @Test
    void askingToResetAnUnknownAddressLooksTheSameAndSendsNothing() {
        ResponseEntity<Map<String, Object>> unknown =
                post("/api/v1/auth/forgot-password", Map.of("email", "no-such-user@example.com"), null);

        assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(unknown.getBody()).isNull();
        assertThat(post("/api/v1/auth/forgot-password", Map.of("email", "not-an-email"), null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(mailsTo("no-such-user@example.com")).isEmpty();
    }

    @Test
    void resetEmailsToOneAddressAreLimitedPerHour() {
        String email = "flood@example.com";
        register(email);

        for (int request = 0; request < 6; request++) {
            assertThat(post("/api/v1/auth/forgot-password", Map.of("email", email), null).getStatusCode())
                    .isEqualTo(HttpStatus.ACCEPTED);
        }

        waitForMail(email, "Reset your MicroLift password");
        pause(Duration.ofSeconds(2));
        assertThat(mailsTo(email)).filteredOn(mail -> String.valueOf(mail.get("Subject")).startsWith("Reset"))
                .hasSize(3);
    }

    @Test
    void aSignedInUserChangesTheirPasswordWithTheCurrentOne() {
        User donor = user(User.Role.DONOR);
        Map<String, Object> session = login(donor.getEmail(), PASSWORD).getBody();
        String accessToken = (String) session.get("token");

        assertThat(post("/api/v1/auth/change-password",
                Map.of("currentPassword", "not-my-password", "newPassword", "Changed-pass-9"), accessToken).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(post("/api/v1/auth/change-password",
                Map.of("currentPassword", PASSWORD, "newPassword", "Changed-pass-9"), accessToken).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        assertThat(login(donor.getEmail(), "Changed-pass-9").getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(post("/api/v1/auth/refresh", Map.of("refreshToken", session.get("refreshToken")), null).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void whatAdministratorsDoIsRecordedAndOnlyTheyCanReadIt() {
        User beneficiary = withKycDocument(user(User.Role.BENEFICIARY));
        User admin = user(User.Role.ADMIN);
        String adminToken = tokenFor(admin);

        post("/api/v1/auth/verify-user/" + beneficiary.getId() + "?status=VERIFIED", null, adminToken);
        delete("/api/v1/admin/users/" + beneficiary.getId(), adminToken);

        ResponseEntity<Map<String, Object>> trail = get("/api/v1/admin/audit?size=100", adminToken);
        assertThat(trail.getStatusCode()).isEqualTo(HttpStatus.OK);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) trail.getBody().get("items");
        assertThat(items)
                .filteredOn(item -> String.valueOf(beneficiary.getId()).equals(item.get("targetId")))
                .extracting(item -> item.get("action"), item -> item.get("detail"),
                        item -> ((Number) item.get("actorId")).longValue(), item -> item.get("actorRoles"))
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("USER_DELETED", null, admin.getId(), "ADMIN"),
                        org.assertj.core.groups.Tuple.tuple("USER_KYC_REVIEWED", "VERIFIED", admin.getId(), "ADMIN"));
        assertThat(get("/api/v1/admin/audit", tokenFor(user(User.Role.DONOR))).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(get("/api/v1/admin/audit", null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(get("/api/v1/admin/audit?size=5000", adminToken).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(get("/api/v1/admin/audit?size=101", adminToken).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void anInvitedAdministratorChoosesTheirOwnPasswordFromTheEmailedLink() {
        User admin = user(User.Role.ADMIN);
        String adminToken = tokenFor(admin);
        String email = "invited-admin@example.com";

        ResponseEntity<Map<String, Object>> invited = post("/api/v1/admin/administrators",
                Map.of("fullName", "Invited Admin", "email", email), adminToken);

        assertThat(invited.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(invited.getBody()).containsEntry("role", "ADMIN").containsEntry("email", email)
                .doesNotContainKey("password");
        // Nobody can sign in to the account until its owner has chosen a password.
        assertThat(login(email, PASSWORD).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(login(email, "").getStatusCode()).isNotEqualTo(HttpStatus.OK);

        String mail = waitForMail(email, "You have been made a MicroLift administrator");
        assertThat(mail).contains("https://app.microlift.example/reset-password?token=").contains("Hello Invited Admin");
        assertThat(post("/api/v1/auth/reset-password",
                Map.of("token", tokenIn(mail), "newPassword", "Chosen-by-me-77"), null).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        Map<String, Object> session = login(email, "Chosen-by-me-77").getBody();
        assertThat(session).containsEntry("role", "ADMIN").containsEntry("emailVerified", true);
        assertThat(getList("/api/v1/admin/administrators", (String) session.get("token")).getBody())
                .extracting(item -> item.get("email")).contains(email, admin.getEmail());

        // The invitation is in the audit trail under the inviting administrator.
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items =
                (List<Map<String, Object>>) get("/api/v1/admin/audit?size=100", adminToken).getBody().get("items");
        assertThat(items)
                .filteredOn(item -> "ADMIN_INVITED".equals(item.get("action")))
                .extracting(item -> item.get("targetId"), item -> ((Number) item.get("actorId")).longValue())
                .contains(org.assertj.core.groups.Tuple.tuple(String.valueOf(invited.getBody().get("id")), admin.getId()));
    }

    @Test
    void anAdministratorCannotBeInvitedOverAnExistingAccountOrWithABadAddress() {
        String adminToken = tokenFor(user(User.Role.ADMIN));
        User donor = user(User.Role.DONOR);

        assertThat(post("/api/v1/admin/administrators",
                Map.of("fullName", "Taken", "email", donor.getEmail()), adminToken).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(post("/api/v1/admin/administrators",
                Map.of("fullName", "", "email", "not-an-email"), adminToken).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        // The existing account is untouched: still a donor, still signs in with its own password.
        assertThat(login(donor.getEmail(), PASSWORD).getBody()).containsEntry("role", "DONOR");
    }

    private ResponseEntity<Map<String, Object>> register(String email) {
        return post("/api/v1/auth/register",
                Map.of("fullName", "Test Person", "email", email, "password", PASSWORD, "role", "DONOR"), null);
    }

    private ResponseEntity<Map<String, Object>> login(String email, String password) {
        return post("/api/v1/auth/login", Map.of("email", email, "password", password), null);
    }

    private static String tokenIn(String mailText) {
        Matcher matcher = LINK_TOKEN.matcher(mailText);
        assertThat(matcher.find()).as("a link token in the email").isTrue();
        return matcher.group(1);
    }

    private String waitForNewToken(String to, String subjectStart, String oldToken) {
        Instant deadline = Instant.now().plusSeconds(20);
        while (Instant.now().isBefore(deadline)) {
            for (Map<String, Object> mail : mailsTo(to)) {
                if (String.valueOf(mail.get("Subject")).startsWith(subjectStart)) {
                    String token = tokenIn(textOf(mail));
                    if (!token.equals(oldToken)) {
                        return token;
                    }
                }
            }
            pause(Duration.ofMillis(250));
        }
        throw new AssertionError("No second email '" + subjectStart + "' arrived for " + to);
    }
}
