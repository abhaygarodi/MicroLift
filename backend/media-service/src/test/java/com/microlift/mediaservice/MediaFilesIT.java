package com.microlift.mediaservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.mediaservice.service.FileService;
import com.microlift.mediaservice.storage.ObjectStore;
import com.microlift.mediaservice.support.IntegrationTestBase;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Uploading and reading files against a real object store: a public image can be fetched
 * by anyone, a private document only through a link that is signed, handed to the right
 * people, written down and soon useless.
 */
class MediaFilesIT extends IntegrationTestBase {

    @Autowired
    private ObjectStore store;

    @Autowired
    private FileService files;

    // ---- public images ----

    @Test
    void anImageIsAnnouncedSentStraightToStorageAndThenFetchedByAnyone() {
        String owner = user(newUserId());
        byte[] image = png(2_000);

        ResponseEntity<Map<String, Object>> announced = announce("CAMPAIGN_IMAGE", PNG, image.length, owner);

        assertThat(announced.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Map<String, Object> ticket = announced.getBody();
        assertThat(ticket).containsEntry("method", "PUT").containsEntry("headers", Map.of("Content-Type", PNG));
        assertThat(Instant.parse((String) ticket.get("expiresAt"))).isAfter(Instant.now().plusSeconds(60));
        Object fileId = ticket.get("fileId");
        // Until the bytes are there and checked, the file does not exist for anyone.
        assertThat(fetch(address("/api/media/files/" + fileId)).statusCode()).isEqualTo(404);

        assertThat(send(ticket, image, PNG)).isEqualTo(200);
        ResponseEntity<Map<String, Object>> completed = complete(fileId, owner);

        assertThat(completed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(completed.getBody()).containsEntry("id", fileId).containsEntry("purpose", "CAMPAIGN_IMAGE")
                .containsEntry("contentType", PNG).containsEntry("sizeBytes", 2_000)
                .containsEntry("url", "https://api.microlift.example/api/media/files/" + fileId);
        // Completing again changes nothing.
        assertThat(complete(fileId, owner).getBody()).isEqualTo(completed.getBody());

        HttpResponse<byte[]> redirect = fetch(address("/api/media/files/" + fileId));
        assertThat(redirect.statusCode()).isEqualTo(302);
        assertThat(redirect.headers().firstValue("Cache-Control")).get().asString().contains("max-age=3300");
        HttpResponse<byte[]> picture = fetch(redirect.headers().firstValue("Location").orElseThrow());
        assertThat(picture.statusCode()).isEqualTo(200);
        assertThat(picture.body()).isEqualTo(image);
        assertThat(picture.headers().firstValue("Content-Type")).contains(PNG);
        // The address also works with an extension, as older records have it.
        assertThat(fetch(address("/api/media/files/" + fileId + ".png")).statusCode()).isEqualTo(302);
    }

    @Test
    void anUploadLinkTakesOnlyTheFileThatWasAnnounced() {
        String owner = user(newUserId());
        Map<String, Object> ticket = announce("CAMPAIGN_IMAGE", PNG, 1_000, owner).getBody();

        // Another type, and a larger file than announced: the store itself refuses both.
        assertThat(send(ticket, png(1_000), "image/jpeg")).isEqualTo(403);
        assertThat(send(ticket, png(50_000), PNG)).isEqualTo(403);
        // Nothing was stored, so there is nothing to complete.
        assertThat(complete(ticket.get("fileId"), owner).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void aFileThatIsNotWhatItClaimsToBeIsDiscarded() {
        String owner = user(newUserId());
        // Announced as a picture, but the bytes are a PDF of the same size.
        Map<String, Object> ticket = announce("CAMPAIGN_IMAGE", PNG, 1_500, owner).getBody();
        Object fileId = ticket.get("fileId");
        assertThat(send(ticket, pdf(1_500), PNG)).isEqualTo(200);
        String key = keyOf(fileId);

        ResponseEntity<Map<String, Object>> completed = complete(fileId, owner);

        assertThat(completed.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat((String) completed.getBody().get("detail")).contains("not the kind of file");
        assertThat(store.sizeOf(true, key)).isEmpty();
        assertThat(complete(fileId, owner).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(fetch(address("/api/media/files/" + fileId)).statusCode()).isEqualTo(404);
    }

    @Test
    void whatMayBeUploadedIsDecidedBeforeALinkIsGiven() {
        String owner = user(newUserId());

        // A campaign image must be a picture; a program or a web page is never accepted.
        assertThat(announce("CAMPAIGN_IMAGE", PDF, 1_000, owner).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(announce("KYC_DOCUMENT", "text/html", 1_000, owner).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(announce("KYC_DOCUMENT", "image/svg+xml", 1_000, owner).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        // 5 MB for a picture, 10 MB for a document.
        assertThat(announce("CAMPAIGN_IMAGE", PNG, 5 * 1024 * 1024 + 1, owner).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(announce("KYC_DOCUMENT", PDF, 5 * 1024 * 1024 + 1, owner).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        assertThat(announce("KYC_DOCUMENT", PDF, 10 * 1024 * 1024 + 1, owner).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(announce("SOMETHING_ELSE", PNG, 1_000, owner).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ResponseEntity<Map<String, Object>> empty = post("/api/media/uploads", Map.of(), owner);
        assertThat(empty.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(empty.getBody().get("errors")).asString().contains("purpose").contains("contentType")
                .contains("sizeBytes");
    }

    @Test
    void oneUserCannotPileUpUnfinishedUploads() {
        String owner = user(newUserId());
        for (int i = 0; i < 20; i++) {
            assertThat(announce("CAMPAIGN_IMAGE", PNG, 1_000, owner).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        }

        assertThat(announce("CAMPAIGN_IMAGE", PNG, 1_000, owner).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        // Somebody else is not affected.
        assertThat(announce("CAMPAIGN_IMAGE", PNG, 1_000, user(newUserId())).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void uploadsThatWereNeverFinishedAreRemovedWithWhatTheyLeftInStorage() {
        String owner = user(newUserId());
        Map<String, Object> old = announce("KYC_DOCUMENT", PDF, 900, owner).getBody();
        assertThat(send(old, pdf(900), PDF)).isEqualTo(200);
        Map<String, Object> recent = announce("KYC_DOCUMENT", PDF, 900, owner).getBody();
        String oldKey = keyOf(old.get("fileId"));
        jdbc.update("UPDATE files SET created_at = created_at - INTERVAL 25 HOUR WHERE id = ?", old.get("fileId"));

        assertThat(files.removeAbandonedUploads()).isGreaterThanOrEqualTo(1);

        assertThat(rowsFor(old.get("fileId"))).isZero();
        assertThat(store.sizeOf(false, oldKey)).isEmpty();
        assertThat(rowsFor(recent.get("fileId"))).isEqualTo(1);
    }

    // ---- private documents ----

    @Test
    void aPrivateDocumentOpensOnlyThroughALinkGivenToItsOwnerOrAnAdministrator() {
        long ownerId = newUserId();
        String owner = user(ownerId);
        byte[] document = pdf(4_000);
        Map<String, Object> file = uploaded("KYC_DOCUMENT", PDF, document, owner);
        Object fileId = file.get("id");
        assertThat(file).containsEntry("url", "https://api.microlift.example/api/media/documents/" + fileId);

        // It is not a public file, and to another user it does not exist.
        assertThat(fetch(address("/api/media/files/" + fileId)).statusCode()).isEqualTo(404);
        assertThat(get("/api/media/documents/" + fileId, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(get("/api/media/documents/" + fileId, user(newUserId())).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        ResponseEntity<Map<String, Object>> forOwner = get("/api/media/documents/" + fileId, owner);
        ResponseEntity<Map<String, Object>> forAdmin = get("/api/media/documents/" + fileId, ADMIN);

        assertThat(forOwner.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(forOwner.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(forAdmin.getStatusCode()).isEqualTo(HttpStatus.OK);
        String link = (String) forOwner.getBody().get("url");
        HttpResponse<byte[]> opened = fetch(link);
        assertThat(opened.statusCode()).isEqualTo(200);
        assertThat(opened.body()).isEqualTo(document);
        assertThat(opened.headers().firstValue("Content-Type")).contains(PDF);
        assertThat(opened.headers().firstValue("Content-Disposition")).contains("inline");

        // Without the signature, or with one that was tampered with, the store refuses.
        assertThat(fetch(link.substring(0, link.indexOf('?'))).statusCode()).isEqualTo(403);
        assertThat(fetch(tampered(link)).statusCode()).isEqualTo(403);
        // The signature is for this document only.
        Map<String, Object> other = uploaded("KYC_DOCUMENT", PDF, pdf(4_000), user(newUserId()));
        assertThat(fetch(link.replace(keyOf(fileId), keyOf(other.get("id")))).statusCode()).isEqualTo(403);
    }

    @Test
    void aLinkToAPrivateDocumentStopsWorking() {
        String owner = user(newUserId());
        Object fileId = uploaded("CAMPAIGN_DOCUMENT", PDF, pdf(1_200), owner).get("id");
        Map<String, Object> answer = get("/api/media/documents/" + fileId, owner).getBody();
        String link = (String) answer.get("url");
        assertThat(Instant.parse((String) answer.get("expiresAt"))).isBefore(Instant.now().plusSeconds(4));
        assertThat(fetch(link).statusCode()).isEqualTo(200);

        pause(Duration.ofSeconds(5));

        assertThat(fetch(link).statusCode()).isEqualTo(403);
        // A new link is one request away for those entitled to it.
        assertThat(fetch((String) get("/api/media/documents/" + fileId, owner).getBody().get("url")).statusCode())
                .isEqualTo(200);
    }

    @Test
    void everyLinkHandedOutIsWrittenDown() {
        long ownerId = newUserId();
        Object fileId = uploaded("KYC_DOCUMENT", PNG, png(800), user(ownerId)).get("id");
        get("/api/media/documents/" + fileId, user(ownerId));
        get("/api/media/documents/" + fileId, ADMIN);
        // Someone who is refused gets no link, so nothing is recorded for them.
        get("/api/media/documents/" + fileId, user(newUserId()));

        ResponseEntity<List<Map<String, Object>>> log = getList("/api/media/documents/" + fileId + "/access-log", ADMIN);

        assertThat(log.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(log.getBody()).hasSize(2);
        assertThat(log.getBody().get(0)).containsEntry("actorId", 1).containsEntry("actorRoles", "ADMIN");
        assertThat(log.getBody().get(1)).containsEntry("actorId", (int) ownerId);
        assertThat(Instant.parse((String) log.getBody().get(0).get("accessedAt")))
                .isBetween(Instant.now().minusSeconds(60), Instant.now().plusSeconds(5));
        assertThat(getList("/api/media/documents/" + fileId + "/access-log", user(ownerId)).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void anotherServiceLearnsWhoseFileItIsOnlyWithTheOwnersOrAnAdministratorsToken() {
        long ownerId = newUserId();
        Object fileId = uploaded("KYC_DOCUMENT", PDF, pdf(700), user(ownerId)).get("id");

        assertThat(get("/internal/media/files/" + fileId, user(ownerId)).getBody())
                .containsEntry("id", fileId).containsEntry("ownerId", (int) ownerId)
                .containsEntry("purpose", "KYC_DOCUMENT").containsEntry("status", "READY")
                .containsEntry("contentType", PDF).containsEntry("sizeBytes", 700);
        assertThat(get("/internal/media/files/" + fileId, ADMIN).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(get("/internal/media/files/" + fileId, user(newUserId())).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(get("/internal/media/files/" + fileId, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        // An upload that was only announced is described as pending, so nobody records it as a document.
        Object pending = announce("KYC_DOCUMENT", PDF, 700, user(ownerId)).getBody().get("fileId");
        assertThat(get("/internal/media/files/" + pending, user(ownerId)).getBody()).containsEntry("status", "PENDING");
    }

    // ---- the one-request upload of the current web app ----

    @Test
    void theCurrentWebAppStillUploadsInOneRequest() {
        String owner = user(newUserId());
        byte[] image = png(3_000);

        // The name and its extension are ignored: the bytes decide.
        ResponseEntity<Map<String, Object>> picture = uploadInOneRequest(image, "holiday.exe", null, owner);

        assertThat(picture.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(picture.getBody()).containsEntry("purpose", "CAMPAIGN_IMAGE").containsEntry("contentType", PNG);
        String url = (String) picture.getBody().get("url");
        assertThat(url).startsWith("https://api.microlift.example/api/media/files/");
        HttpResponse<byte[]> redirect = fetch(address(url.substring("https://api.microlift.example".length())));
        assertThat(fetch(redirect.headers().firstValue("Location").orElseThrow()).body()).isEqualTo(image);

        ResponseEntity<Map<String, Object>> document = uploadInOneRequest(pdf(2_000), "aadhaar.pdf", "KYC_DOCUMENT", owner);
        assertThat(document.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((String) document.getBody().get("url"))
                .isEqualTo("https://api.microlift.example/api/media/documents/" + document.getBody().get("id"));
        assertThat(fetch(address("/api/media/files/" + document.getBody().get("id"))).statusCode()).isEqualTo(404);
    }

    @Test
    void theOneRequestUploadRefusesWhatIsNotAnImageOrAPdf() {
        String owner = user(newUserId());

        ResponseEntity<Map<String, Object>> program = uploadInOneRequest("MZ this is a program".getBytes(), "photo.png",
                null, owner);

        assertThat(program.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(program.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(uploadInOneRequest(pdf(500), "scan.pdf", null, owner).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(uploadInOneRequest(png(5 * 1024 * 1024 + 1), "big.png", null, owner).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(uploadInOneRequest(new byte[0], "empty.png", null, owner).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void anAddressThatIsNotAFileIsNotFound() {
        for (String name : List.of("nothing-here.png", "00000000-0000-0000-0000-000000000000", "..%2F..%2Fetc%2Fpasswd")) {
            assertThat(fetch(address("/api/media/files/" + name)).statusCode()).isIn(400, 404);
        }
        ResponseEntity<Map<String, Object>> missing = get("/api/media/documents/00000000-0000-0000-0000-000000000000", ADMIN);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missing.getBody()).containsEntry("detail", "File not found");
    }

    // ---- helpers ----

    private String keyOf(Object fileId) {
        return jdbc.queryForObject("SELECT object_key FROM files WHERE id = ?", String.class, fileId);
    }

    private int rowsFor(Object fileId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM files WHERE id = ?", Integer.class, fileId);
    }

    /** The same link with the last character of its signature changed. */
    private static String tampered(String link) {
        int at = link.indexOf("X-Amz-Signature=") + "X-Amz-Signature=".length();
        char replaced = link.charAt(at) == '0' ? '1' : '0';
        return link.substring(0, at) + replaced + link.substring(at + 1);
    }

    private static void pause(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
