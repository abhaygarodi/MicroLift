package com.microlift.campaignservice.service;

import com.microlift.campaignservice.dto.CampaignRequest;
import com.microlift.campaignservice.dto.DocumentRequest;
import com.microlift.campaignservice.entity.Campaign;
import com.microlift.campaignservice.entity.Document;
import com.microlift.common.security.CurrentUser;
import java.util.List;

public interface CampaignService {

    /**
     * Creates a campaign for the beneficiary named in the request. Its picture and
     * documents must be files the caller or the beneficiary uploaded to the media service.
     */
    Campaign createCampaign(CurrentUser caller, CampaignRequest request);

    List<Campaign> getAllActiveCampaigns();

    Campaign getCampaignById(Long id);

    List<Campaign> getCampaignsByBeneficiary(Long beneficiaryId);

    List<Campaign> getPendingCampaigns();

    List<Campaign> getCompletedCampaigns();

    Campaign verifyCampaign(Long id, String status);

    void deleteCampaign(Long id);

    /** Adds a document the caller or the beneficiary uploaded to the media service. */
    Campaign attachDocument(CurrentUser caller, Long campaignId, DocumentRequest request);

    Document getDocument(Long documentId);
}
