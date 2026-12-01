package com.microlift.campaignservice.service;

import com.microlift.campaignservice.dto.CampaignRequest;
import com.microlift.campaignservice.entity.Campaign;
import com.microlift.campaignservice.entity.Document;
import com.microlift.campaignservice.repository.CampaignRepository;
import com.microlift.campaignservice.repository.DocumentRepository;
import com.microlift.common.error.ResourceNotFoundException;
import java.util.Arrays;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional(readOnly = true)
public class CampaignServiceImpl implements CampaignService {

    private static final String VERIFICATION_DOCUMENT = "VERIFICATION_DOC";

    private final CampaignRepository campaignRepository;
    private final DocumentRepository documentRepository;
    private final StorageService storageService;

    public CampaignServiceImpl(CampaignRepository campaignRepository, DocumentRepository documentRepository,
            StorageService storageService) {
        this.campaignRepository = campaignRepository;
        this.documentRepository = documentRepository;
        this.storageService = storageService;
    }

    @Override
    @Transactional
    public Campaign createCampaign(CampaignRequest request) {
        Campaign campaign = Campaign.builder()
                .title(request.getTitle())
                .description(request.getDescription())
                .category(request.getCategory())
                .goalAmount(request.getGoalAmount())
                .location(request.getLocation())
                .imageUrl(imageUrlOrPlaceholder(request))
                .endDate(request.getEndDate())
                .beneficiaryId(request.getBeneficiaryId())
                .status(Campaign.Status.PENDING)
                .build();
        if (request.getDocumentUrls() != null) {
            for (String documentUrl : request.getDocumentUrls()) {
                campaign.getDocuments().add(document(campaign, documentUrl, VERIFICATION_DOCUMENT));
            }
        }
        // Documents are saved with the campaign (cascade), so the returned campaign lists them.
        return campaignRepository.save(campaign);
    }

    @Override
    @Transactional
    public Campaign uploadDocument(Long campaignId, String documentType, MultipartFile file) {
        Campaign campaign = getCampaignById(campaignId);
        String documentUrl = storageService.store(file);
        campaign.getDocuments().add(document(campaign, documentUrl, documentType));
        return campaignRepository.save(campaign);
    }

    @Override
    public Document getDocument(Long documentId) {
        return documentRepository.findById(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
    }

    @Override
    public List<Campaign> getAllActiveCampaigns() {
        return campaignRepository.findByStatus(Campaign.Status.ACTIVE);
    }

    @Override
    public List<Campaign> getCompletedCampaigns() {
        return campaignRepository.findByStatus(Campaign.Status.COMPLETED);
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
        campaign.setStatus(newStatus);
        return campaignRepository.save(campaign);
    }

    @Override
    @Transactional
    public void updateCampaignRaisedAmount(Long id, Double amount) {
        Campaign campaign = getCampaignById(id);
        double totalRaised = campaign.getRaisedAmount() + amount;
        campaign.setRaisedAmount(totalRaised);
        if (campaign.getGoalAmount() != null && totalRaised >= campaign.getGoalAmount()) {
            campaign.setStatus(Campaign.Status.COMPLETED);
        }
        campaignRepository.save(campaign);
    }

    @Override
    @Transactional
    public void deleteCampaign(Long id) {
        if (!campaignRepository.existsById(id)) {
            throw new ResourceNotFoundException("Campaign not found");
        }
        campaignRepository.deleteById(id);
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

    /** A campaign without its own picture gets a neutral stock image until one is uploaded. */
    private static String imageUrlOrPlaceholder(CampaignRequest request) {
        String imageUrl = request.getImageUrl();
        if (imageUrl != null && !imageUrl.isBlank()) {
            return imageUrl;
        }
        String seed = request.getCategory().name().toLowerCase() + System.currentTimeMillis();
        return "https://picsum.photos/seed/" + seed + "/800/600";
    }
}
