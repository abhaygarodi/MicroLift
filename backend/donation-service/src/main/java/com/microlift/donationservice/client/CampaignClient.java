package com.microlift.donationservice.client;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Calls the campaign service over HTTP with explicit timeouts.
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
        restClient.put()
                .uri("/api/campaigns/{id}/add-funds?amount={amount}", campaignId, amount)
                .retrieve()
                .toBodilessEntity();
    }
}
