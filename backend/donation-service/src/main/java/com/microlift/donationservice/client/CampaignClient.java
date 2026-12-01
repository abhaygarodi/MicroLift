package com.microlift.donationservice.client;

import com.microlift.common.error.ResourceNotFoundException;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Calls the campaign service over HTTP with explicit timeouts, passing on the access token
 * of the user whose request is being handled so the campaign service can check it too.
 *
 * <p>This synchronous funds update is temporary: it is replaced by an outbox and
 * RabbitMQ in the money-path phase (see docs/adr/0004).
 */
@Component
public class CampaignClient {

    private final RestClient restClient;

    public CampaignClient(RestClient.Builder builder,
            @Value("${microlift.services.campaign.url}") String baseUrl,
            @Value("${microlift.services.campaign.connect-timeout:2s}") Duration connectTimeout,
            @Value("${microlift.services.campaign.read-timeout:5s}") Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        this.restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    public void addFunds(Long campaignId, Double amount) {
        try {
            restClient.put()
                    .uri("/internal/campaigns/{id}/funds?amount={amount}", campaignId, amount)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + callerToken())
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ResourceNotFoundException("Campaign not found");
        } catch (RestClientException ex) {
            // Timeouts, refused connections and 5xx answers: the caller should retry later.
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The campaign service is not available", ex);
        }
    }

    /** The access token of the request in progress. There is always one: every endpoint needs it. */
    private static String callerToken() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return jwt.getToken().getTokenValue();
        }
        throw new IllegalStateException("No access token to pass on to the campaign service");
    }
}
