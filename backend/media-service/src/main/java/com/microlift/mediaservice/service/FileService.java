package com.microlift.mediaservice.service;

import com.microlift.common.audit.AuditLog;
import com.microlift.common.error.ConflictException;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.security.CurrentUser;
import com.microlift.mediaservice.dto.MediaResponses.AccessLogEntry;
import com.microlift.mediaservice.dto.MediaResponses.DocumentLink;
import com.microlift.mediaservice.dto.MediaResponses.FileDescription;
import com.microlift.mediaservice.dto.MediaResponses.FileResponse;
import com.microlift.mediaservice.dto.MediaResponses.UploadTicket;
import com.microlift.mediaservice.entity.StoredFile;
import com.microlift.mediaservice.entity.StoredFile.Purpose;
import com.microlift.mediaservice.files.FileTypes;
import com.microlift.mediaservice.repository.StoredFileRepository;
import com.microlift.mediaservice.storage.ObjectStore;
import com.microlift.mediaservice.storage.StorageProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Uploaded files. The bytes are in object storage; this service decides who may put a file
 * there and who may read it.
 *
 * <p>A file is uploaded in three steps. The uploader announces it (what it is for, its type
 * and size) and gets a link that accepts exactly that file for a few minutes. The browser
 * sends the bytes straight to storage. The uploader then says it is done, and only if the
 * stored bytes have the announced size and really are of the announced type does the file
 * become usable.
 *
 * <p>Campaign images are public. KYC and campaign documents are private: nothing but a
 * link signed for a few minutes opens them, such a link is given only to the file's owner
 * and to administrators, and every one handed out is written down.
 */
@Service
public class FileService {

    private static final Logger log = LoggerFactory.getLogger(FileService.class);
    private static final Pattern FILE_ID =
            Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    /** One user can have this many uploads announced and not finished. */
    private static final int MAX_UNFINISHED_UPLOADS = 20;
    private static final int CLEANUP_BATCH = 200;
    private static final String NOT_FOUND = "File not found";

    private final StoredFileRepository files;
    private final ObjectStore store;
    private final StorageProperties storage;
    private final JdbcTemplate jdbc;
    private final AuditLog audit;
    private final String apiBaseUrl;
    private final Duration uploadLinkTtl;
    private final Duration documentLinkTtl;
    private final Duration publicLinkTtl;
    private final Duration abandonAfter;

    public FileService(StoredFileRepository files, ObjectStore store, StorageProperties storage, JdbcTemplate jdbc,
            AuditLog audit,
            @Value("${microlift.media.public-base-url:http://localhost:8080}") String apiBaseUrl,
            @Value("${microlift.media.upload-link-ttl:10m}") Duration uploadLinkTtl,
            @Value("${microlift.media.document-link-ttl:5m}") Duration documentLinkTtl,
            @Value("${microlift.media.public-link-ttl:1h}") Duration publicLinkTtl,
            @Value("${microlift.media.abandon-uploads-after:24h}") Duration abandonAfter) {
        this.files = files;
        this.store = store;
        this.storage = storage;
        this.jdbc = jdbc;
        this.audit = audit;
        this.apiBaseUrl = apiBaseUrl.endsWith("/") ? apiBaseUrl.substring(0, apiBaseUrl.length() - 1) : apiBaseUrl;
        this.uploadLinkTtl = uploadLinkTtl;
        this.documentLinkTtl = documentLinkTtl;
        this.publicLinkTtl = publicLinkTtl;
        this.abandonAfter = abandonAfter;
    }

    // ---- uploading ----

    /** Step one: reserves a place for a file and returns the link the browser sends it to. */
    public UploadTicket announce(CurrentUser user, Purpose purpose, String contentType, long sizeBytes) {
        String type = contentType.trim().toLowerCase(Locale.ROOT);
        requireAcceptable(purpose, type, sizeBytes);
        if (files.countByOwnerIdAndStatus(user.id(), StoredFile.Status.PENDING) >= MAX_UNFINISHED_UPLOADS) {
            throw new ConflictException("You have too many unfinished uploads. Try again later.");
        }
        StoredFile file = files.save(newFile(user, purpose, type, sizeBytes));
        String link = store.linkToUpload(purpose.isPublic(), file.getObjectKey(), type, sizeBytes, uploadLinkTtl);
        return new UploadTicket(file.getId(), link, "PUT", Map.of("Content-Type", type),
                Instant.now().plus(uploadLinkTtl));
    }

    /** Step three: checks what arrived in storage and, if it is what was announced, makes the file usable. */
    public FileResponse complete(CurrentUser user, String fileId) {
        StoredFile file = find(fileId);
        if (!user.is(file.getOwnerId())) {
            throw new ResourceNotFoundException(NOT_FOUND);
        }
        if (file.isReady()) {
            return response(file);
        }
        boolean isPublic = file.getPurpose().isPublic();
        Long stored = store.sizeOf(isPublic, file.getObjectKey()).orElseThrow(
                () -> new ConflictException("The file has not been uploaded yet. Send it to the upload link first."));
        if (stored != file.getSizeBytes()) {
            discard(file);
            throw new IllegalArgumentException("The uploaded file is not the size that was announced. Start again.");
        }
        byte[] head = store.firstBytes(isPublic, file.getObjectKey(), FileTypes.HEAD_BYTES);
        if (!file.getContentType().equals(FileTypes.recognise(head).orElse(null))) {
            discard(file);
            throw new IllegalArgumentException("The uploaded file is not the kind of file that was announced. Start again.");
        }
        file.ready(Instant.now());
        return response(files.save(file));
    }

    /**
     * The whole upload in one request, with the bytes passing through this service. Kept for
     * the current web app; new clients announce and upload directly.
     */
    public FileResponse storeDirectly(CurrentUser user, Purpose purpose, MultipartFile upload) {
        byte[] content;
        try {
            content = upload.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the uploaded file", e);
        }
        String type = FileTypes.recognise(Arrays.copyOf(content, Math.min(content.length, FileTypes.HEAD_BYTES)))
                .orElseThrow(() -> new IllegalArgumentException("This file type is not accepted. Upload an image or a PDF."));
        requireAcceptable(purpose, type, content.length);
        StoredFile file = newFile(user, purpose, type, content.length);
        store.put(purpose.isPublic(), file.getObjectKey(), type, content);
        file.ready(Instant.now());
        return response(files.save(file));
    }

    // ---- reading ----

    /** Where a public file can be fetched from right now. Private and unfinished files do not exist here. */
    public String publicLocation(String fileId) {
        StoredFile file = find(fileId);
        if (!file.getPurpose().isPublic() || !file.isReady()) {
            throw new ResourceNotFoundException(NOT_FOUND);
        }
        String cdn = storage.publicCdnUrl();
        if (cdn != null && !cdn.isBlank()) {
            return (cdn.endsWith("/") ? cdn : cdn + "/") + file.getObjectKey();
        }
        return store.linkToRead(true, file.getObjectKey(), file.getContentType(), publicLinkTtl);
    }

    /** How long a browser may remember where a public file was. Shorter than the link lives. */
    public Duration publicLocationLifetime() {
        return publicLinkTtl.compareTo(Duration.ofMinutes(10)) > 0 ? publicLinkTtl.minusMinutes(5) : Duration.ZERO;
    }

    /**
     * A short-lived link to a private document, for its owner or an administrator. To
     * anyone else the file does not exist. Each link handed out is recorded.
     */
    @Transactional
    public DocumentLink linkToDocument(CurrentUser caller, String fileId) {
        StoredFile file = visibleTo(caller, fileId);
        if (file.getPurpose().isPublic() || !file.isReady()) {
            throw new ResourceNotFoundException(NOT_FOUND);
        }
        jdbc.update("INSERT INTO file_access_log (file_id, actor_id, actor_roles, accessed_at)"
                + " VALUES (?, ?, ?, UTC_TIMESTAMP(6))", file.getId(), caller.id(),
                String.join(",", caller.roles().stream().sorted().toList()));
        audit.record(caller, "DOCUMENT_LINK_ISSUED", "FILE", file.getId(),
                "purpose=" + file.getPurpose() + " ownerId=" + file.getOwnerId());
        return new DocumentLink(store.linkToRead(false, file.getObjectKey(), file.getContentType(), documentLinkTtl),
                Instant.now().plus(documentLinkTtl));
    }

    /** What another MicroLift service may know about a file, asked with the token of its owner or an administrator. */
    public FileDescription describe(CurrentUser caller, String fileId) {
        StoredFile file = visibleTo(caller, fileId);
        return FileDescription.of(file, addressOf(file));
    }

    /** Who was given a link to a private document, newest first. */
    public List<AccessLogEntry> accessLog(String fileId) {
        StoredFile file = find(fileId);
        return jdbc.query("SELECT actor_id, actor_roles, accessed_at FROM file_access_log WHERE file_id = ?"
                + " ORDER BY id DESC LIMIT 200",
                (row, n) -> new AccessLogEntry(row.getLong(1), row.getString(2),
                        row.getObject(3, LocalDateTime.class).toInstant(ZoneOffset.UTC)), file.getId());
    }

    // ---- housekeeping ----

    /** Removes uploads that were announced and never finished, together with anything they left in storage. */
    @Scheduled(fixedDelayString = "${microlift.media.cleanup-interval-ms:3600000}",
            initialDelayString = "${microlift.media.cleanup-interval-ms:3600000}")
    public int removeAbandonedUploads() {
        List<StoredFile> abandoned = files.findByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(StoredFile.Status.PENDING,
                Instant.now().minus(abandonAfter), Limit.of(CLEANUP_BATCH));
        int removed = 0;
        for (StoredFile file : abandoned) {
            try {
                discard(file);
                removed++;
            } catch (RuntimeException e) {
                log.warn("Could not remove the abandoned upload {}: {}", file.getId(), e.getMessage());
            }
        }
        if (removed > 0) {
            log.info("Removed {} uploads that were never finished", removed);
        }
        return removed;
    }

    // ---- helpers ----

    private StoredFile find(String fileId) {
        // An address may carry an extension (".png"); the name is the part before it.
        String id = fileId == null ? "" : fileId.toLowerCase(Locale.ROOT);
        id = id.contains(".") ? id.substring(0, id.indexOf('.')) : id;
        if (!FILE_ID.matcher(id).matches()) {
            throw new ResourceNotFoundException(NOT_FOUND);
        }
        return files.findById(id).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
    }

    private StoredFile visibleTo(CurrentUser caller, String fileId) {
        StoredFile file = find(fileId);
        if (!caller.isAdmin() && !caller.is(file.getOwnerId())) {
            throw new ResourceNotFoundException(NOT_FOUND);
        }
        return file;
    }

    private static void requireAcceptable(Purpose purpose, String contentType, long sizeBytes) {
        if (!FileTypes.isAllowed(purpose, contentType)) {
            throw new IllegalArgumentException(purpose == Purpose.CAMPAIGN_IMAGE
                    ? "This file type is not accepted. Upload a PNG, JPEG, GIF or WebP image."
                    : "This file type is not accepted. Upload an image or a PDF.");
        }
        long limit = FileTypes.maxBytes(purpose);
        if (sizeBytes <= 0 || sizeBytes > limit) {
            throw new IllegalArgumentException("The file is too large. The limit is " + limit / (1024 * 1024) + " MB.");
        }
    }

    private static StoredFile newFile(CurrentUser user, Purpose purpose, String contentType, long sizeBytes) {
        String id = UUID.randomUUID().toString();
        ZonedDateTime today = ZonedDateTime.now(ZoneOffset.UTC);
        String key = String.format(Locale.ROOT, "%s/%04d/%02d/%s.%s", purpose.name().toLowerCase(Locale.ROOT)
                .replace('_', '-'), today.getYear(), today.getMonthValue(), id, FileTypes.extension(contentType));
        return new StoredFile(id, user.id(), purpose, contentType, sizeBytes, key, Instant.now());
    }

    private void discard(StoredFile file) {
        store.delete(file.getPurpose().isPublic(), file.getObjectKey());
        files.delete(file);
    }

    private FileResponse response(StoredFile file) {
        return new FileResponse(file.getId(), file.getPurpose().name(), file.getContentType(), file.getSizeBytes(),
                addressOf(file));
    }

    /** The address other records keep for a file: where it is shown, or where a link to it is asked for. */
    private String addressOf(StoredFile file) {
        return apiBaseUrl + (file.getPurpose().isPublic() ? "/api/media/files/" : "/api/media/documents/") + file.getId();
    }
}
