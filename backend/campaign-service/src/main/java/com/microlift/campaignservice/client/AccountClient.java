package com.microlift.campaignservice.client;

import com.microlift.common.error.ConflictException;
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
 * Asks the auth service one question while an administrator approves a campaign: has the
 * beneficiary's identity been checked? The call has explicit timeouts and passes on the
 * administrator's access token; the auth service answers administrators only, with the
 * account's role and identity-check status and no contact details.
 *
 * <p>If the auth service cannot be reached, the answer is an error and the campaign is not
 * approved: a campaign never goes live on a guess.
 */
@Component
public class AccountClient {

    /** The identity-check status that lets a beneficiary's campaign go live. */
    public static final String VERIFIED = "VERIFIED";

    private final RestClient restClient;

    public AccountClient(RestClient.Builder builder,
            @Value("${microlift.services.auth.url}") String baseUrl,
            @Value("${microlift.services.auth.connect-timeout:2s}") Duration connectTimeout,
            @Value("${microlift.services.auth.read-timeout:5s}") Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        this.restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    /** Where the account's identity check stands: PENDING, VERIFIED or REJECTED. */
    public String identityStatus(long userId) {
        try {
            IdentityStatus status = restClient.get()
                    .uri("/internal/users/{id}/identity", userId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + callerToken())
                    .retrieve()
                    .body(IdentityStatus.class);
            if (status == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The account service sent an empty answer");
            }
            return status.kycStatus();
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ConflictException("The beneficiary of this campaign no longer has an account");
        } catch (RestClientException ex) {
            // Timeouts, refused connections, 5xx answers and refusals of the token alike.
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The account service is not available", ex);
        }
    }

    /** The access token of the request in progress. There is always one: only administrators get here. */
    private static String callerToken() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return jwt.getToken().getTokenValue();
        }
        throw new IllegalStateException("No access token to pass on to the account service");
    }

    /** What the auth service says about an account. */
    public record IdentityStatus(Long userId, String role, String kycStatus) {
    }
}
