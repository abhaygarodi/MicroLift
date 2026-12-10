package com.microlift.donationservice.payments;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Razorpay over its REST API. The same class serves test mode and live mode: which one is
 * decided by the key pair it is given ({@code rzp_test_...} or {@code rzp_live_...}).
 *
 * <p>See https://razorpay.com/docs/api/ for the calls used here: create an order, fetch a
 * payment, capture a payment, and the two signature schemes (checkout and webhook).
 */
public class RazorpayPaymentGateway implements PaymentGateway {

    private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
    };

    private final RestClient api;
    private final String keyId;
    private final String keySecret;
    private final String webhookSecret;

    public RazorpayPaymentGateway(RestClient.Builder builder, String baseUrl, String keyId, String keySecret,
            String webhookSecret, Duration connectTimeout, Duration readTimeout) {
        this.keyId = keyId;
        this.keySecret = keySecret;
        this.webhookSecret = webhookSecret;
        JdkClientHttpRequestFactory requestFactory =
                new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(connectTimeout).build());
        requestFactory.setReadTimeout(readTimeout);
        String credentials = Base64.getEncoder().encodeToString((keyId + ":" + keySecret).getBytes(StandardCharsets.UTF_8));
        this.api = builder.baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + credentials)
                .build();
    }

    @Override
    public String name() {
        return "RAZORPAY";
    }

    @Override
    public String publicKeyId() {
        return keyId;
    }

    @Override
    public GatewayOrder createOrder(long amountMinor, String currency, String receipt) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("amount", amountMinor);
        request.put("currency", currency);
        request.put("receipt", receipt);
        Map<String, Object> order = call(() -> api.post().uri("/v1/orders")
                .contentType(MediaType.APPLICATION_JSON).body(request).retrieve().body(JSON));
        return new GatewayOrder(text(order, "id"), number(order, "amount"), text(order, "currency"));
    }

    /** Razorpay signs {@code order_id|payment_id} with the key secret. */
    @Override
    public boolean isValidCheckoutSignature(String orderId, String paymentId, String signature) {
        byte[] message = (orderId + "|" + paymentId).getBytes(StandardCharsets.UTF_8);
        return HmacSignatures.matches(message, keySecret, signature);
    }

    @Override
    public GatewayPayment fetchPayment(String paymentId) {
        return payment(call(() -> api.get().uri("/v1/payments/{id}", paymentId).retrieve().body(JSON)));
    }

    /**
     * Razorpay answers a request for an ID it does not have with 400 and "The id provided
     * does not exist". Only that answer (or a 404) means "no such payment"; anything else
     * that is not a payment means Razorpay could not be asked.
     */
    @Override
    public Optional<GatewayPayment> findPayment(String paymentId) {
        try {
            return Optional.of(fetchPayment(paymentId));
        } catch (ResponseStatusException e) {
            if (e.getCause() instanceof HttpClientErrorException answer && saysTheIdDoesNotExist(answer)) {
                return Optional.empty();
            }
            throw e;
        }
    }

    private static boolean saysTheIdDoesNotExist(HttpClientErrorException answer) {
        return answer.getStatusCode().value() == HttpStatus.NOT_FOUND.value()
                || (answer.getStatusCode().value() == HttpStatus.BAD_REQUEST.value()
                        && answer.getResponseBodyAsString().contains("does not exist"));
    }

    @Override
    public List<GatewayPayment> paymentsOfOrder(String orderId) {
        return items(call(() -> api.get().uri("/v1/orders/{id}/payments", orderId).retrieve().body(JSON)));
    }

    /** Razorpay's list of payments: {@code from} and {@code to} in Unix seconds, newest first. */
    @Override
    public List<GatewayPayment> paymentsCreated(Instant from, Instant to, int skip, int count) {
        if (count < 1 || count > MAX_PAGE || skip < 0) {
            throw new IllegalArgumentException("count must be 1 to " + MAX_PAGE + " and skip not negative");
        }
        return items(call(() -> api.get().uri(uri -> uri.path("/v1/payments")
                .queryParam("from", from.getEpochSecond())
                .queryParam("to", to.getEpochSecond())
                .queryParam("skip", skip)
                .queryParam("count", count)
                .build()).retrieve().body(JSON)));
    }

    /** The payments in one of Razorpay's collections ({@code {"entity":"collection","items":[...]}}). */
    @SuppressWarnings("unchecked")
    private static List<GatewayPayment> items(Map<String, Object> collection) {
        List<GatewayPayment> payments = new ArrayList<>();
        if (collection.get("items") instanceof List<?> items) {
            for (Object item : items) {
                if (item instanceof Map<?, ?> entity) {
                    payments.add(payment((Map<String, Object>) entity));
                }
            }
        }
        return payments;
    }

    @Override
    public GatewayPayment capture(String paymentId, long amountMinor, String currency) {
        Map<String, Object> request = Map.of("amount", amountMinor, "currency", currency);
        return payment(call(() -> api.post().uri("/v1/payments/{id}/capture", paymentId)
                .contentType(MediaType.APPLICATION_JSON).body(request).retrieve().body(JSON)));
    }

    /** Razorpay signs the raw webhook body with the webhook secret, which is separate from the key secret. */
    @Override
    public boolean isValidWebhookSignature(byte[] rawBody, String signature) {
        return HmacSignatures.matches(rawBody, webhookSecret, signature);
    }

    /** Reads a payment in the shape Razorpay uses in API answers and in webhooks alike. */
    public static GatewayPayment payment(Map<String, Object> entity) {
        PaymentState state = switch (String.valueOf(entity.get("status"))) {
            case "captured" -> PaymentState.CAPTURED;
            case "authorized" -> PaymentState.AUTHORIZED;
            case "failed" -> PaymentState.FAILED;
            case "refunded" -> PaymentState.REFUNDED;
            default -> PaymentState.CREATED;
        };
        return new GatewayPayment(text(entity, "id"), text(entity, "order_id"), number(entity, "amount"),
                text(entity, "currency"), state, text(entity, "method"), number(entity, "fee"), number(entity, "tax"),
                number(entity, "amount_refunded"));
    }

    private static Map<String, Object> call(java.util.function.Supplier<Map<String, Object>> request) {
        try {
            Map<String, Object> answer = request.get();
            if (answer == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The payment provider sent an empty answer");
            }
            return answer;
        } catch (RestClientException e) {
            // Timeouts, refused connections and error answers: the caller may retry.
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The payment provider is not available", e);
        }
    }

    private static String text(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private static long number(Map<String, Object> map, String key) {
        return map.get(key) instanceof Number number ? number.longValue() : 0L;
    }
}
