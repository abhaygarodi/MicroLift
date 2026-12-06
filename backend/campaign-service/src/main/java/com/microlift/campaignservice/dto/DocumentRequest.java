package com.microlift.campaignservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A document to attach to a campaign. {@code url} names a file the caller uploaded to the
 * media service as CAMPAIGN_DOCUMENT; {@code type} says what it is, for example "FEE_LETTER".
 */
public record DocumentRequest(
        @NotBlank(message = "Document address is required")
        @Size(max = 1024, message = "Document address is too long")
        String url,

        @NotBlank(message = "Document type is required")
        @Size(max = 50, message = "Document type is too long")
        String type) {
}
