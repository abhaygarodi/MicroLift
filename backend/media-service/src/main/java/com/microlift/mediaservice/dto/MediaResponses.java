package com.microlift.mediaservice.dto;

import com.microlift.mediaservice.entity.StoredFile;
import java.time.Instant;
import java.util.Map;

/** What the media service answers with. */
public final class MediaResponses {

    private MediaResponses() {
    }

    /**
     * Where the browser sends the bytes. {@code method} and {@code headers} must be used
     * exactly as given, and the body must be the file itself, of the announced size.
     */
    public record UploadTicket(String fileId, String uploadUrl, String method, Map<String, String> headers,
            Instant expiresAt) {
    }

    /**
     * A stored file. {@code url} is the address other MicroLift records keep for it: for a
     * public file it shows the file, for a private one it answers its owner and
     * administrators with a short-lived link.
     */
    public record FileResponse(String id, String purpose, String contentType, long sizeBytes, String url) {
    }

    /** A link that opens a private document until {@code expiresAt}. */
    public record DocumentLink(String url, Instant expiresAt) {
    }

    /**
     * What other MicroLift services may know about a file before they refer to it.
     * {@code url} is the address they keep for it.
     */
    public record FileDescription(String id, Long ownerId, String purpose, String status, String contentType,
            long sizeBytes, String url) {

        public static FileDescription of(StoredFile file, String url) {
            return new FileDescription(file.getId(), file.getOwnerId(), file.getPurpose().name(),
                    file.getStatus().name(), file.getContentType(), file.getSizeBytes(), url);
        }
    }

    /** One time a link to a private document was handed out. */
    public record AccessLogEntry(Long actorId, String actorRoles, Instant accessedAt) {
    }
}
