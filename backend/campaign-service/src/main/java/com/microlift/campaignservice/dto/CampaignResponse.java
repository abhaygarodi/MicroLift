package com.microlift.campaignservice.dto;

import com.microlift.campaignservice.entity.Campaign;
import com.microlift.common.money.Paise;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * What the API tells callers about a campaign.
 *
 * <p>Amounts are given twice: {@code goalAmountMinor} and {@code raisedAmountMinor} are the
 * exact values in paise; {@code goalAmount} and {@code raisedAmount} are the same in rupees,
 * kept because the current web app reads them.
 */
public record CampaignResponse(
        Long id,
        String title,
        String description,
        String category,
        Double goalAmount,
        Double raisedAmount,
        Long goalAmountMinor,
        long raisedAmountMinor,
        String currency,
        String location,
        String imageUrl,
        LocalDate endDate,
        String status,
        Long beneficiaryId,
        List<DocumentResponse> documents,
        LocalDateTime createdAt) {

    /** For the beneficiary who owns the campaign and for administrators: includes its documents. */
    public static CampaignResponse withDocuments(Campaign campaign) {
        return of(campaign, campaign.getDocuments() == null ? List.of()
                : campaign.getDocuments().stream().map(DocumentResponse::from).toList());
    }

    /**
     * For everyone else. Verification documents are identity and medical papers, so the
     * public view never lists them.
     */
    public static CampaignResponse publicView(Campaign campaign) {
        return of(campaign, List.of());
    }

    private static CampaignResponse of(Campaign campaign, List<DocumentResponse> documents) {
        Long goal = campaign.getGoalAmountMinor();
        return new CampaignResponse(
                campaign.getId(),
                campaign.getTitle(),
                campaign.getDescription(),
                campaign.getCategory() == null ? null : campaign.getCategory().name(),
                goal == null ? null : Paise.toRupees(goal),
                Paise.toRupees(campaign.getRaisedAmountMinor()),
                goal,
                campaign.getRaisedAmountMinor(),
                Paise.CURRENCY,
                campaign.getLocation(),
                campaign.getImageUrl(),
                campaign.getEndDate(),
                campaign.getStatus() == null ? null : campaign.getStatus().name(),
                campaign.getBeneficiaryId(),
                documents,
                campaign.getCreatedAt());
    }
}
