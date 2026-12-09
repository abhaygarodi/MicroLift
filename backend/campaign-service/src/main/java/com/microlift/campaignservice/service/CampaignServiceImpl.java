package com.microlift.campaignservice.service;

import com.microlift.campaignservice.client.AccountClient;
import com.microlift.campaignservice.dto.CampaignRequest;
import com.microlift.campaignservice.dto.CampaignSummary;
import com.microlift.campaignservice.dto.DocumentRequest;
import com.microlift.campaignservice.entity.Campaign;
import com.microlift.campaignservice.entity.Document;
import com.microlift.campaignservice.repository.CampaignRepository;
import com.microlift.campaignservice.repository.DocumentRepository;
import com.microlift.common.error.ConflictException;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.files.MediaFiles;
import com.microlift.common.security.CurrentUser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CampaignServiceImpl implements CampaignService {

    private static final String VERIFICATION_DOCUMENT = "VERIFICATION_DOC";
    private static final int MAX_DOCUMENTS = 20;

    private final CampaignRepository campaignRepository;
    private final DocumentRepository documentRepository;
    private final MediaFiles mediaFiles;
    private final AccountClient accounts;

    public CampaignServiceImpl(CampaignRepository campaignRepository, DocumentRepository documentRepository,
            MediaFiles mediaFiles, AccountClient accounts) {
        this.campaignRepository = campaignRepository;
        this.documentRepository = documentRepository;
        this.mediaFiles = mediaFiles;
        this.accounts = accounts;
    }

    @Override
    @Transactional
    public Campaign createCampaign(CurrentUser caller, CampaignRequest request) {
        // Every file is checked with the media service before anything is written. What is
        // kept is the address the media service gives the file, never what the client sent.
        String imageUrl = pictureOrPlaceholder(caller, request);
        List<String> documentUrls = new ArrayList<>();
        if (request.getDocumentUrls() != null) {
            for (String documentUrl : request.getDocumentUrls()) {
                documentUrls.add(uploadedDocument(caller, request.getBeneficiaryId(), documentUrl));
            }
        }
        Campaign campaign = Campaign.builder()
                .title(request.getTitle())
                .description(request.getDescription())
                .category(request.getCategory())
                .goalAmountMinor(request.getGoalAmountMinor())
                .location(request.getLocation())
                .imageUrl(imageUrl)
                .endDate(request.getEndDate())
                .beneficiaryId(request.getBeneficiaryId())
                .status(Campaign.Status.PENDING)
                .build();
        for (String documentUrl : documentUrls) {
            campaign.getDocuments().add(document(campaign, documentUrl, VERIFICATION_DOCUMENT));
        }
        // Documents are saved with the campaign (cascade), so the returned campaign lists them.
        return campaignRepository.save(campaign);
    }

    @Override
    @Transactional
    public Campaign attachDocument(CurrentUser caller, Long campaignId, DocumentRequest request) {
        Campaign campaign = getCampaignById(campaignId);
        if (campaign.getDocuments().size() >= MAX_DOCUMENTS) {
            throw new ConflictException("This campaign already has " + MAX_DOCUMENTS + " documents.");
        }
        String documentUrl = uploadedDocument(caller, campaign.getBeneficiaryId(), request.url());
        campaign.getDocuments().add(document(campaign, documentUrl, request.type().trim()));
        return campaignRepository.save(campaign);
    }

    @Override
    public Document getDocument(Long documentId) {
        return documentRepository.findById(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
    }

    @Override
    public Page<Campaign> getActiveCampaigns(Campaign.Category category, int page, int size) {
        return campaignRepository.findByUrgency(Campaign.Status.ACTIVE, category, PageRequest.of(page, size));
    }

    @Override
    public Page<Campaign> getCompletedCampaigns(int page, int size) {
        return campaignRepository.findByStatusOrderByIdDesc(Campaign.Status.COMPLETED, PageRequest.of(page, size));
    }

    @Override
    public List<Campaign> getPayableCampaigns() {
        return campaignRepository.findByStatusInAndRaisedAmountMinorGreaterThanOrderByTitleAscIdAsc(
                List.of(Campaign.Status.ACTIVE, Campaign.Status.COMPLETED), 0);
    }

    @Override
    public CampaignSummary getSummary() {
        return CampaignSummary.from(
                campaignRepository.totals(List.of(Campaign.Status.ACTIVE, Campaign.Status.COMPLETED)));
    }

    @Override
    public List<Campaign> getCampaignsByBeneficiary(Long beneficiaryId) {
        return campaignRepository.findByBeneficiaryId(beneficiaryId);
    }

    @Override
    public List<Campaign> getPendingCampaigns() {
        return campaignRepository.findByStatus(Campaign.Status.PENDING);
    }

    @Override
    public Campaign getCampaignById(Long id) {
        return campaignRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign not found"));
    }

    @Override
    @Transactional
    public Campaign verifyCampaign(Long id, String status) {
        Campaign.Status newStatus = parseStatus(status);
        Campaign campaign = getCampaignById(id);
        if (newStatus == Campaign.Status.ACTIVE && campaign.getStatus() != Campaign.Status.ACTIVE
                && !AccountClient.VERIFIED.equals(accounts.identityStatus(campaign.getBeneficiaryId()))) {
            throw new ConflictException(
                    "Accept the beneficiary's identity document before approving the campaign");
        }
        campaign.setStatus(newStatus);
        return campaignRepository.save(campaign);
    }

    @Override
    @Transactional
    public void deleteCampaign(Long id) {
        Campaign campaign = campaignRepository.findForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign not found"));
        // Donations, payouts and the reconciliation refer to the campaign; its record stays.
        if (campaign.getRaisedAmountMinor() > 0) {
            throw new ConflictException("A campaign that has received money cannot be deleted. Take it down instead:"
                    + " it stops taking donations and its records are kept.");
        }
        campaignRepository.delete(campaign);
    }

    private static Document document(Campaign campaign, String url, String type) {
        return Document.builder().url(url).type(type).status(Document.Status.PENDING).campaign(campaign).build();
    }

    private static Campaign.Status parseStatus(String value) {
        return Arrays.stream(Campaign.Status.values())
                .filter(status -> status.name().equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Status must be PENDING, ACTIVE, COMPLETED or REJECTED"));
    }

    /** The address of a finished private document that the caller or the beneficiary uploaded. */
    private String uploadedDocument(CurrentUser caller, Long beneficiaryId, String address) {
        return mediaFiles.require(address, MediaFiles.CAMPAIGN_DOCUMENT, "The document", beneficiaryId, caller.id()).url();
    }

    /**
     * The campaign's picture: a public image uploaded by the caller or the beneficiary. A
     * campaign without its own picture gets a neutral stock image until one is uploaded.
     * No other address is accepted, so a campaign page never loads a picture from a place
     * somebody else controls.
     */
    private String pictureOrPlaceholder(CurrentUser caller, CampaignRequest request) {
        String imageUrl = request.getImageUrl();
        if (imageUrl != null && !imageUrl.isBlank()) {
            return mediaFiles.require(imageUrl, MediaFiles.CAMPAIGN_IMAGE, "The campaign picture",
                    request.getBeneficiaryId(), caller.id()).url();
        }
        String seed = request.getCategory().name().toLowerCase() + System.currentTimeMillis();
        return "https://picsum.photos/seed/" + seed + "/800/600";
    }
}
