package com.microlift.mediaservice.controller;

import com.microlift.common.security.CurrentUser;
import com.microlift.mediaservice.dto.MediaResponses.FileDescription;
import com.microlift.mediaservice.service.FileService;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Calls made by other MicroLift services, never by a browser; the gateway does not route
 * {@code /internal/**}. Before a service records a file as someone's KYC or campaign
 * document it asks here what the file is, passing on the token of the user it acts for. A
 * file is described only to its owner and to administrators.
 */
@RestController
@RequestMapping("/internal/media")
@Hidden
public class InternalMediaController {

    private final FileService files;

    public InternalMediaController(FileService files) {
        this.files = files;
    }

    @GetMapping("/files/{fileId}")
    public FileDescription describe(@AuthenticationPrincipal Jwt jwt, @PathVariable String fileId) {
        return files.describe(CurrentUser.from(jwt), fileId);
    }
}
