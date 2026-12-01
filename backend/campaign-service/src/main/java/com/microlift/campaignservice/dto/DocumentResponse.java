package com.microlift.campaignservice.dto;

import com.microlift.campaignservice.entity.Document;

public record DocumentResponse(Long id, String url, String type, String status) {

    public static DocumentResponse from(Document document) {
        return new DocumentResponse(
                document.getId(),
                document.getUrl(),
                document.getType(),
                document.getStatus() == null ? null : document.getStatus().name());
    }
}
