package com.microlift.campaignservice.dto;

import com.microlift.campaignservice.entity.Campaign;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** What the API tells callers about a campaign. Field names match what the web app reads. */
public record CampaignResponse(
        Long id,
        String title,
        String description,
        String category,
        Double goalAmount,
        Double raisedAmount,
        String location,
        String imageUrl,
        LocalDate endDate,
        String status,
        Long beneficiaryId,
        List<DocumentResponse> documents,
        LocalDateTime createdAt) {

    public static CampaignResponse from(Campaign campaign) {
        return new CampaignResponse(
                campaign.getId(),
                campaign.getTitle(),
                campaign.getDescription(),
                campaign.getCategory() == null ? null : campaign.getCategory().name(),
                campaign.getGoalAmount(),
                campaign.getRaisedAmount(),
                campaign.getLocation(),
                campaign.getImageUrl(),
                campaign.getEndDate(),
                campaign.getStatus() == null ? null : campaign.getStatus().name(),
                campaign.getBeneficiaryId(),
                campaign.getDocuments() == null ? List.of()
                        : campaign.getDocuments().stream().map(DocumentResponse::from).toList(),
                campaign.getCreatedAt());
    }
}
