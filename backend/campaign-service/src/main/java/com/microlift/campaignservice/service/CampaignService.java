package com.microlift.campaignservice.service;

import com.microlift.campaignservice.dto.CampaignRequest;
import com.microlift.campaignservice.dto.CampaignSummary;
import com.microlift.campaignservice.dto.DocumentRequest;
import com.microlift.campaignservice.entity.Campaign;
import com.microlift.campaignservice.entity.Document;
import com.microlift.common.security.CurrentUser;
import java.util.List;
import org.springframework.data.domain.Page;

public interface CampaignService {

    /**
     * Creates a campaign for the beneficiary named in the request. Its picture and
     * documents must be files the caller or the beneficiary uploaded to the media service.
     */
    Campaign createCampaign(CurrentUser caller, CampaignRequest request);

    /** A page of the campaigns open for donations, most urgent first; all categories when it is null. */
    Page<Campaign> getActiveCampaigns(Campaign.Category category, int page, int size);

    Campaign getCampaignById(Long id);

    List<Campaign> getCampaignsByBeneficiary(Long beneficiaryId);

    List<Campaign> getPendingCampaigns();

    /** A page of the campaigns that reached their goal, newest first. */
    Page<Campaign> getCompletedCampaigns(int page, int size);

    /** Campaigns open or fully funded that raised money, which a payout can be made from. */
    List<Campaign> getPayableCampaigns();

    CampaignSummary getSummary();

    Campaign verifyCampaign(Long id, String status);

    void deleteCampaign(Long id);

    /** Adds a document the caller or the beneficiary uploaded to the media service. */
    Campaign attachDocument(CurrentUser caller, Long campaignId, DocumentRequest request);

    Document getDocument(Long documentId);
}
