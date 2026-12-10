package com.microlift.donationservice.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.microlift.donationservice.payments.PaymentGateway.GatewayOrder;
import com.microlift.donationservice.payments.PaymentGateway.GatewayPayment;
import com.microlift.donationservice.payments.PaymentGateway.PaymentState;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

/** The Razorpay client against a local server that answers the way Razorpay's API does. */
class RazorpayPaymentGatewayTest {

    private static final String KEY_ID = "rzp_test_unitTestKeyId";
    private static final String KEY_SECRET = "unit-test-key-secret";
    private static final String WEBHOOK_SECRET = "unit-test-webhook-secret";

    private HttpServer razorpay;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private RazorpayPaymentGateway gateway;

    @BeforeEach
    void startServer() throws IOException {
        razorpay = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        razorpay.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getRawQuery();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestMethod() + " " + path + (query == null ? "" : "?" + query) + " " + body + " ["
                    + exchange.getRequestHeaders().getFirst("Authorization") + "]");
            String answer;
            int status = 200;
            if (path.equals("/v1/orders")) {
                answer = "{\"id\":\"order_ABC\",\"amount\":25050,\"currency\":\"INR\",\"status\":\"created\"}";
            } else if (path.equals("/v1/payments/pay_authorized")) {
                answer = payment("pay_authorized", "authorized", "null", "null");
            } else if (path.equals("/v1/payments/pay_authorized/capture") || path.equals("/v1/payments/pay_captured")) {
                answer = payment(path.split("/")[3], "captured", "591", "90");
            } else if (path.equals("/v1/orders/order_ABC/payments")) {
                answer = "{\"entity\":\"collection\",\"count\":2,\"items\":[" + payment("pay_failed", "failed", "null", "null")
                        + "," + payment("pay_captured", "captured", "591", "90") + "]}";
            } else if (path.equals("/v1/payments")) {
                answer = "{\"entity\":\"collection\",\"count\":2,\"items\":[" + payment("pay_captured", "captured", "591", "90")
                        + "," + payment("pay_failed", "failed", "null", "null") + "]}";
            } else if (path.equals("/v1/orders/order_untouched/payments")) {
                answer = "{\"entity\":\"collection\",\"count\":0,\"items\":[]}";
            } else if (path.equals("/v1/payments/pay_partly_refunded")) {
                answer = payment("pay_partly_refunded", "captured", "591", "90").replace("}", ",\"amount_refunded\":5000}");
            } else if (path.equals("/v1/payments/pay_denied")) {
                status = 401;
                answer = "{\"error\":{\"code\":\"BAD_REQUEST_ERROR\",\"description\":\"Authentication failed\"}}";
            } else if (path.equals("/v1/payments/pay_failed")) {
                answer = payment("pay_failed", "failed", "null", "null");
            } else {
                status = 400;
                answer = "{\"error\":{\"code\":\"BAD_REQUEST_ERROR\",\"description\":\"The id provided does not exist\"}}";
            }
            byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        razorpay.start();
        gateway = new RazorpayPaymentGateway(RestClient.builder(), "http://localhost:" + razorpay.getAddress().getPort(),
                KEY_ID, KEY_SECRET, WEBHOOK_SECRET, Duration.ofSeconds(2), Duration.ofSeconds(5));
    }

    @AfterEach
    void stopServer() {
        razorpay.stop(0);
    }

    @Test
    void anOrderIsCreatedInPaiseWithTheKeyPairAsBasicCredentials() {
        GatewayOrder order = gateway.createOrder(25_050, "INR", "donation-7");

        assertThat(order).isEqualTo(new GatewayOrder("order_ABC", 25_050, "INR"));
        String expectedCredentials = Base64.getEncoder().encodeToString((KEY_ID + ":" + KEY_SECRET).getBytes());
        assertThat(requests).singleElement().satisfies(request -> assertThat(request)
                .startsWith("POST /v1/orders ")
                .contains("\"amount\":25050").contains("\"currency\":\"INR\"").contains("\"receipt\":\"donation-7\"")
                .endsWith("[Basic " + expectedCredentials + "]"));
        assertThat(gateway.name()).isEqualTo("RAZORPAY");
        assertThat(gateway.publicKeyId()).isEqualTo(KEY_ID);
    }

    @Test
    void aPaymentIsReadWithItsStateFeeAndTax() {
        GatewayPayment captured = gateway.fetchPayment("pay_captured");
        GatewayPayment failed = gateway.fetchPayment("pay_failed");

        assertThat(captured).isEqualTo(new GatewayPayment("pay_captured", "order_ABC", 25_050, "INR",
                PaymentState.CAPTURED, "upi", 591, 90, 0));
        assertThat(failed.state()).isEqualTo(PaymentState.FAILED);
        assertThat(failed.feeMinor()).isZero();
    }

    @Test
    void aPaymentThatMayNotExistIsLookedUpForTheReconciliation() {
        assertThat(gateway.findPayment("pay_captured")).get()
                .extracting(GatewayPayment::state, GatewayPayment::refundedMinor)
                .containsExactly(PaymentState.CAPTURED, 0L);
        // Part of the money went back to the donor: the payment is still "captured".
        assertThat(gateway.findPayment("pay_partly_refunded")).get()
                .extracting(GatewayPayment::state, GatewayPayment::refundedMinor)
                .containsExactly(PaymentState.CAPTURED, 5_000L);
        // "The id provided does not exist" is an answer: there is no such payment.
        assertThat(gateway.findPayment("pay_unknown")).isEmpty();
        // Any other refusal is not an answer about the payment, and must never be read as "no such payment".
        assertThatThrownBy(() -> gateway.findPayment("pay_denied"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
        razorpay.stop(0);
        assertThatThrownBy(() -> gateway.findPayment("pay_captured")).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void everyPaymentAttemptOfAnOrderCanBeListed() {
        assertThat(gateway.paymentsOfOrder("order_ABC"))
                .extracting(GatewayPayment::id, GatewayPayment::state, GatewayPayment::feeMinor)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("pay_failed", PaymentState.FAILED, 0L),
                        org.assertj.core.groups.Tuple.tuple("pay_captured", PaymentState.CAPTURED, 591L));
        assertThat(gateway.paymentsOfOrder("order_untouched")).isEmpty();
        assertThat(requests.get(0)).startsWith("GET /v1/orders/order_ABC/payments ");
    }

    @Test
    void thePaymentsCreatedInATimeRangeAreReadAPageAtATime() {
        Instant from = Instant.parse("2026-12-08T00:00:00Z");
        Instant to = Instant.parse("2026-12-10T00:00:00Z");

        List<GatewayPayment> page = gateway.paymentsCreated(from, to, 100, 100);

        assertThat(page).extracting(GatewayPayment::id, GatewayPayment::state).containsExactly(
                org.assertj.core.groups.Tuple.tuple("pay_captured", PaymentState.CAPTURED),
                org.assertj.core.groups.Tuple.tuple("pay_failed", PaymentState.FAILED));
        assertThat(requests).singleElement().satisfies(request -> assertThat(request).startsWith("GET /v1/payments?from="
                + from.getEpochSecond() + "&to=" + to.getEpochSecond() + "&skip=100&count=100 "));
        // Razorpay gives at most 100 to a page.
        assertThatThrownBy(() -> gateway.paymentsCreated(from, to, 0, 101)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anAuthorisedPaymentCanBeCaptured() {
        assertThat(gateway.fetchPayment("pay_authorized").state()).isEqualTo(PaymentState.AUTHORIZED);

        GatewayPayment captured = gateway.capture("pay_authorized", 25_050, "INR");

        assertThat(captured.state()).isEqualTo(PaymentState.CAPTURED);
        assertThat(requests.get(1)).startsWith("POST /v1/payments/pay_authorized/capture ")
                .contains("\"amount\":25050").contains("\"currency\":\"INR\"");
    }

    @Test
    void anErrorOrASilentProviderBecomesABadGatewayAnswer() {
        assertThatThrownBy(() -> gateway.fetchPayment("pay_unknown"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));

        razorpay.stop(0);
        assertThatThrownBy(() -> gateway.createOrder(1_000, "INR", "donation-8"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void theCheckoutSignatureCoversTheOrderAndThePaymentWithTheKeySecret() throws Exception {
        String valid = hmac("order_ABC|pay_captured", KEY_SECRET);

        assertThat(gateway.isValidCheckoutSignature("order_ABC", "pay_captured", valid)).isTrue();
        assertThat(gateway.isValidCheckoutSignature("order_ABC", "pay_captured", valid.toUpperCase())).isTrue();
        assertThat(gateway.isValidCheckoutSignature("order_ABC", "pay_other", valid)).isFalse();
        assertThat(gateway.isValidCheckoutSignature("order_XYZ", "pay_captured", valid)).isFalse();
        assertThat(gateway.isValidCheckoutSignature("order_ABC", "pay_captured", hmac("order_ABC|pay_captured", "guess")))
                .isFalse();
        assertThat(gateway.isValidCheckoutSignature("order_ABC", "pay_captured", null)).isFalse();
        assertThat(gateway.isValidCheckoutSignature("order_ABC", "pay_captured", " ")).isFalse();
    }

    @Test
    void theWebhookSignatureCoversTheExactBodyWithTheWebhookSecret() throws Exception {
        byte[] body = "{\"event\":\"payment.captured\"}".getBytes(StandardCharsets.UTF_8);
        String valid = hmac(new String(body, StandardCharsets.UTF_8), WEBHOOK_SECRET);

        assertThat(gateway.isValidWebhookSignature(body, valid)).isTrue();
        assertThat(gateway.isValidWebhookSignature("{\"event\":\"payment.captured\" }".getBytes(StandardCharsets.UTF_8), valid))
                .isFalse();
        // The key secret is a different secret: a checkout signature is no use on a webhook.
        assertThat(gateway.isValidWebhookSignature(body, hmac(new String(body, StandardCharsets.UTF_8), KEY_SECRET)))
                .isFalse();
    }

    @Test
    void theServiceRefusesToStartWithoutKeysOrWithTheStandInInProduction() {
        PaymentsConfig config = new PaymentsConfig();
        Duration timeout = Duration.ofSeconds(1);

        assertThatThrownBy(() -> config.razorpayPaymentGateway(RestClient.builder(), "https://api.razorpay.com", "", "", "",
                timeout, timeout))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("RAZORPAY_KEY_ID");
        assertThatThrownBy(() -> config.razorpayPaymentGateway(RestClient.builder(), "https://api.razorpay.com", KEY_ID,
                KEY_SECRET, " ", timeout, timeout))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("RAZORPAY_WEBHOOK_SECRET");

        MockEnvironment production = new MockEnvironment();
        production.setActiveProfiles("production");
        assertThatThrownBy(() -> config.fakePaymentGateway(production, "secret"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("production");
        assertThat(config.fakePaymentGateway(new StandardEnvironment(), "secret").name()).isEqualTo("FAKE");
    }

    private static String payment(String id, String status, String fee, String tax) {
        return "{\"id\":\"" + id + "\",\"order_id\":\"order_ABC\",\"amount\":25050,\"currency\":\"INR\",\"status\":\""
                + status + "\",\"method\":\"upi\",\"fee\":" + fee + ",\"tax\":" + tax + "}";
    }

    /** Computed here independently of the code under test. */
    private static String hmac(String message, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        StringBuilder hex = new StringBuilder();
        for (byte b : mac.doFinal(message.getBytes(StandardCharsets.UTF_8))) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }
}
