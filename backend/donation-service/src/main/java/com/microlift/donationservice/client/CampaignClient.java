package com.microlift.donationservice.client;

import com.microlift.common.error.ResourceNotFoundException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;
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
 * Asks the campaign service one question before money is taken: is this campaign open for
 * donations? The call has explicit timeouts and passes on the access token of the user
 * whose request is being handled. The nightly reconciliation also reads campaign totals
 * through it; that call is made for no user and carries no token.
 *
 * <p>Nothing is written through this client. Campaign totals follow the events this service
 * publishes (see OutboxPublisher).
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

    public DonatableCampaign get(Long campaignId) {
        try {
            DonatableCampaign campaign = restClient.get()
                    .uri("/internal/campaigns/{id}", campaignId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + callerToken())
                    .retrieve()
                    .body(DonatableCampaign.class);
            if (campaign == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The campaign service sent an empty answer");
            }
            return campaign;
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ResourceNotFoundException("Campaign not found");
        } catch (RestClientException ex) {
            // Timeouts, refused connections and 5xx answers: the caller should retry later.
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The campaign service is not available", ex);
        }
    }

    /**
     * What the given campaigns show as raised. A campaign the campaign service does not have
     * is missing from the answer. At most 200 campaigns per call; fails if the service
     * cannot be reached.
     */
    public List<RaisedTotal> raisedTotals(Collection<Long> campaignIds) {
        if (campaignIds.isEmpty()) {
            return List.of();
        }
        String ids = campaignIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        RaisedTotal[] totals = restClient.get()
                .uri(uri -> uri.path("/internal/campaigns/raised-totals").queryParam("ids", ids).build())
                .retrieve()
                .body(RaisedTotal[].class);
        if (totals == null) {
            throw new IllegalStateException("The campaign service sent an empty answer");
        }
        return List.of(totals);
    }

    /** The access token of the request in progress. There is always one: every endpoint that gets here needs it. */
    private static String callerToken() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return jwt.getToken().getTokenValue();
        }
        throw new IllegalStateException("No access token to pass on to the campaign service");
    }

    /** A campaign's raised total, and the sum of the donation events the campaign service applied to it. */
    public record RaisedTotal(long campaignId, long raisedMinor, long appliedMinor) {
    }

    /** What the campaign service says about a campaign a donor wants to give to. */
    public record DonatableCampaign(Long id, String status, boolean openForDonations, Long beneficiaryId, String title) {
    }
}
