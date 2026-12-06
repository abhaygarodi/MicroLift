package com.microlift.mediaservice.controller;

import com.microlift.common.security.CurrentUser;
import com.microlift.mediaservice.dto.MediaRequests;
import com.microlift.mediaservice.dto.MediaResponses.AccessLogEntry;
import com.microlift.mediaservice.dto.MediaResponses.DocumentLink;
import com.microlift.mediaservice.dto.MediaResponses.FileResponse;
import com.microlift.mediaservice.dto.MediaResponses.UploadTicket;
import com.microlift.mediaservice.entity.StoredFile.Purpose;
import com.microlift.mediaservice.service.FileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/media")
@Tag(name = "Media", description = "Uploaded files: public campaign images and private documents")
public class MediaController {

    private final FileService files;

    public MediaController(FileService files) {
        this.files = files;
    }

    @PostMapping("/uploads")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Announce a file and get the link to send it to",
            description = "Send the file itself with the returned method and headers to uploadUrl, then call complete.")
    public UploadTicket announce(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody MediaRequests.Upload request) {
        return files.announce(CurrentUser.from(jwt), request.purpose(), request.contentType(), request.sizeBytes());
    }

    @PostMapping("/uploads/{fileId}/complete")
    @Operation(summary = "Finish your upload",
            description = "The stored file is checked against what was announced. 409 if nothing was uploaded yet,"
                    + " 400 if the size or the kind of file differs (the upload is then discarded).")
    public FileResponse complete(@AuthenticationPrincipal Jwt jwt, @PathVariable String fileId) {
        return files.complete(CurrentUser.from(jwt), fileId);
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload a file in one request (current web app; use POST /api/media/uploads)", deprecated = true)
    public FileResponse uploadFile(@AuthenticationPrincipal Jwt jwt, @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "CAMPAIGN_IMAGE") Purpose purpose) {
        return files.storeDirectly(CurrentUser.from(jwt), purpose, file);
    }

    @GetMapping("/files/{fileId:.+}")
    @Operation(summary = "Show a public file (redirects to where it is stored)")
    public ResponseEntity<Void> publicFile(@PathVariable String fileId) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(files.publicLocation(fileId)))
                .cacheControl(CacheControl.maxAge(files.publicLocationLifetime()).cachePublic())
                .build();
    }

    @GetMapping("/documents/{fileId}")
    @Operation(summary = "Get a short-lived link to a private document (its owner and administrators)",
            description = "Every link handed out is recorded. To anyone else the document does not exist.")
    public ResponseEntity<DocumentLink> document(@AuthenticationPrincipal Jwt jwt, @PathVariable String fileId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(files.linkToDocument(CurrentUser.from(jwt), fileId));
    }

    @GetMapping("/documents/{fileId}/access-log")
    @Operation(summary = "Who was given a link to a private document (administrators)")
    public List<AccessLogEntry> accessLog(@PathVariable String fileId) {
        return files.accessLog(fileId);
    }
}
