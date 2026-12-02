package com.microlift.campaignservice.dto;

import com.microlift.campaignservice.entity.Campaign;
import java.time.LocalDate;

/**
 * What the donation service needs to know before it takes money for a campaign: whether it
 * is open, who it belongs to and what it is called.
 */
public record DonatableCampaign(Long id, String status, boolean openForDonations, Long beneficiaryId, LocalDate endDate,
        String title) {

    public static DonatableCampaign from(Campaign campaign, LocalDate today) {
        return new DonatableCampaign(campaign.getId(), campaign.getStatus().name(),
                campaign.isOpenForDonations(today), campaign.getBeneficiaryId(), campaign.getEndDate(), campaign.getTitle());
    }
}
