package com.microlift.common.files;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Checks an uploaded file with the media service before another service accepts it as a
 * KYC document, a campaign document or a campaign picture.
 *
 * <p>A client names a file by its address. This class never trusts that address: it takes
 * the file's ID out of it, asks the media service what the file really is, and hands back
 * the address the media service itself gives the file. The question is asked with the access
 * token of the user whose request is being handled, and the media service answers only to
 * the file's owner and to administrators, so nobody can attach a file they could not open.
 */
public class MediaFiles {

    public static final String CAMPAIGN_IMAGE = "CAMPAIGN_IMAGE";
    public static final String KYC_DOCUMENT = "KYC_DOCUMENT";
    public static final String CAMPAIGN_DOCUMENT = "CAMPAIGN_DOCUMENT";

    private static final String READY = "READY";
    /** A bare file ID, or any address that ends with one (and perhaps a file extension). */
    private static final Pattern ADDRESS = Pattern.compile(
            "(?:.*/)?([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})(?:\\.[a-z0-9]{1,5})?");

    private final RestClient restClient;

    public MediaFiles(RestClient.Builder builder, String baseUrl, Duration connectTimeout, Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        this.restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    /**
     * The uploaded file an address refers to, provided it is finished, is of the wanted
     * purpose and was uploaded by one of the given users.
     *
     * @param what how to call the file in a message to the user, for example "The KYC document"
     * @throws IllegalArgumentException (answered with 400) if the address is not a file of
     *     ours, or the file is not what is wanted
     */
    public UploadedFile require(String address, String purpose, String what, Long... uploaders) {
        Matcher matcher = ADDRESS.matcher(address == null ? "" : address.trim().toLowerCase(Locale.ROOT));
        if (!matcher.matches()) {
            throw new IllegalArgumentException(what + " must be a file uploaded to MicroLift.");
        }
        UploadedFile file = describe(matcher.group(1), what);
        if (!purpose.equals(file.purpose())) {
            throw new IllegalArgumentException(what + " was uploaded as something else. Upload it again.");
        }
        if (!READY.equals(file.status())) {
            throw new IllegalArgumentException(what + " has not finished uploading.");
        }
        if (Arrays.stream(uploaders).noneMatch(uploader -> uploader != null && uploader == file.ownerId())) {
            throw new IllegalArgumentException(what + " was not found. Upload it again.");
        }
        return file;
    }

    private UploadedFile describe(String fileId, String what) {
        try {
            UploadedFile file = restClient.get()
                    .uri("/internal/media/files/{id}", fileId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + callerToken())
                    .retrieve()
                    .body(UploadedFile.class);
            if (file == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The media service sent an empty answer");
            }
            return file;
        } catch (HttpClientErrorException.NotFound ex) {
            // Unknown, or somebody else's: the media service does not say which.
            throw new IllegalArgumentException(what + " was not found. Upload it again.");
        } catch (RestClientException ex) {
            // Timeouts, refused connections and 5xx answers: the caller should retry later.
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The media service is not available", ex);
        }
    }

    private static String callerToken() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return jwt.getToken().getTokenValue();
        }
        throw new IllegalStateException("A file can only be checked while a signed-in user's request is handled");
    }

    /** What the media service says about a file. {@code url} is the file's address on the API. */
    public record UploadedFile(String id, long ownerId, String purpose, String status, String contentType,
            long sizeBytes, String url) {
    }
}
