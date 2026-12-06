package com.microlift.mediaservice.dto;

import com.microlift.mediaservice.entity.StoredFile.Purpose;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** What callers send to the media service. */
public final class MediaRequests {

    private MediaRequests() {
    }

    /** Announces a file the browser is about to send to storage. */
    public record Upload(
            @NotNull(message = "Say what the file is for") Purpose purpose,
            @NotBlank(message = "Content type is required") String contentType,
            @NotNull(message = "Size is required") @Positive(message = "Size must be greater than zero") Long sizeBytes) {
    }
}
