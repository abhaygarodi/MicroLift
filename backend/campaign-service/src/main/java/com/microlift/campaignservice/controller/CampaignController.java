package com.microlift.campaignservice.controller;

import com.microlift.campaignservice.dto.CampaignRequest;
import com.microlift.campaignservice.dto.CampaignResponse;
import com.microlift.campaignservice.dto.CampaignSummary;
import com.microlift.campaignservice.dto.DocumentRequest;
import com.microlift.campaignservice.dto.DocumentResponse;
import com.microlift.campaignservice.entity.Campaign;
import com.microlift.campaignservice.entity.Document;
import com.microlift.campaignservice.service.CampaignService;
import com.microlift.common.audit.AuditLog;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.paging.PageResponse;
import com.microlift.common.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/campaigns")
@Tag(name = "Campaigns", description = "Fundraising campaigns and their documents")
public class CampaignController {

    private final CampaignService campaignService;
    private final AuditLog audit;

    public CampaignController(CampaignService campaignService, AuditLog audit) {
        this.campaignService = campaignService;
        this.audit = audit;
    }

    @PostMapping
    @Operation(summary = "Create a campaign for yourself; it starts as PENDING until an administrator approves it",
            description = "imageUrl and documentUrls name files uploaded to the media service beforehand: a"
                    + " CAMPAIGN_IMAGE and CAMPAIGN_DOCUMENTs. Any other address is refused.")
    public CampaignResponse createCampaign(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CampaignRequest request) {
        // The beneficiary in the request must be the caller: nobody can raise money in another's name.
        CurrentUser caller = CurrentUser.from(jwt);
        caller.requireSelfOrAdmin(request.getBeneficiaryId());
        return CampaignResponse.withDocuments(campaignService.createCampaign(caller, request));
    }

    @GetMapping("/active")
    @Operation(summary = "A page of the campaigns open for donations, most urgent first",
            description = "Most urgent: those that end soonest, then of those the one closest to its goal."
                    + " Give a category to list only that one.")
    @SecurityRequirements
    public PageResponse<CampaignResponse> getActiveCampaigns(
            @RequestParam(required = false) Campaign.Category category,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "Page cannot be negative") int page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "Size must be at least 1")
            @Max(value = PageResponse.MAX_SIZE, message = "Size cannot be more than 100") int size) {
        return publicPage(campaignService.getActiveCampaigns(category, page, size));
    }

    @GetMapping("/completed")
    @Operation(summary = "A page of the campaigns that reached their goal, newest first")
    @SecurityRequirements
    public PageResponse<CampaignResponse> getCompletedCampaigns(
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "Page cannot be negative") int page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "Size must be at least 1")
            @Max(value = PageResponse.MAX_SIZE, message = "Size cannot be more than 100") int size) {
        return publicPage(campaignService.getCompletedCampaigns(page, size));
    }

    @GetMapping("/summary")
    @Operation(summary = "Figures for the whole platform: campaigns open and fully funded, and what they raised")
    @SecurityRequirements
    public CampaignSummary getSummary() {
        return campaignService.getSummary();
    }

    @GetMapping("/payable")
    @Operation(summary = "List the campaigns a payout can be made from (administrators)",
            description = "Open or fully funded campaigns that raised money, by title.")
    public List<CampaignResponse> getPayableCampaigns() {
        return publicViews(campaignService.getPayableCampaigns());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Read a campaign. Its documents are listed only for its owner and administrators")
    @SecurityRequirements
    public CampaignResponse getCampaignById(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        Campaign campaign = campaignService.getCampaignById(id);
        if (jwt != null) {
            CurrentUser caller = CurrentUser.from(jwt);
            if (caller.isAdmin() || caller.is(campaign.getBeneficiaryId())) {
                return CampaignResponse.withDocuments(campaign);
            }
        }
        // A campaign that is not approved yet, or was rejected, does not exist for the public.
        if (campaign.getStatus() != Campaign.Status.ACTIVE && campaign.getStatus() != Campaign.Status.COMPLETED) {
            throw new ResourceNotFoundException("Campaign not found");
        }
        return CampaignResponse.publicView(campaign);
    }

    @GetMapping("/beneficiary/{beneficiaryId}")
    @Operation(summary = "List your own campaigns (administrators: any beneficiary)")
    public List<CampaignResponse> getCampaignsByBeneficiary(@AuthenticationPrincipal Jwt jwt,
            @PathVariable Long beneficiaryId) {
        CurrentUser.from(jwt).requireSelfOrAdmin(beneficiaryId);
        return campaignService.getCampaignsByBeneficiary(beneficiaryId).stream()
                .map(CampaignResponse::withDocuments).toList();
    }

    @GetMapping("/pending")
    @Operation(summary = "List campaigns waiting for approval (administrators)")
    public List<CampaignResponse> getPendingCampaigns() {
        return campaignService.getPendingCampaigns().stream().map(CampaignResponse::withDocuments).toList();
    }

    @PostMapping("/{id}/verify")
    @Operation(summary = "Set the status of a campaign: PENDING, ACTIVE, COMPLETED or REJECTED (administrators)",
            description = "A campaign goes live (ACTIVE) only once its beneficiary's identity is accepted: 409"
                    + " otherwise. The auth service is asked; 502 if it cannot answer.")
    public CampaignResponse verifyCampaign(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @RequestParam String status) {
        Campaign campaign = campaignService.verifyCampaign(id, status);
        audit.record(CurrentUser.from(jwt), "CAMPAIGN_STATUS_CHANGED", "CAMPAIGN", id, campaign.getStatus().name());
        return CampaignResponse.withDocuments(campaign);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a campaign (administrators)",
            description = "409 once the campaign has received money: take it down (REJECTED) instead.")
    public void deleteCampaign(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        campaignService.deleteCampaign(id);
        audit.record(CurrentUser.from(jwt), "CAMPAIGN_DELETED", "CAMPAIGN", id, null);
    }

    @PostMapping("/{id}/documents")
    @Operation(summary = "Attach an uploaded document to your own campaign",
            description = "The document is uploaded to the media service first, as CAMPAIGN_DOCUMENT.")
    public CampaignResponse attachDocument(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody DocumentRequest request) {
        CurrentUser caller = CurrentUser.from(jwt);
        caller.requireSelfOrAdmin(campaignService.getCampaignById(id).getBeneficiaryId());
        return CampaignResponse.withDocuments(campaignService.attachDocument(caller, id, request));
    }

    @GetMapping("/documents/{documentId}")
    @Operation(summary = "Read a document record of your own campaign")
    public DocumentResponse getDocument(@AuthenticationPrincipal Jwt jwt, @PathVariable Long documentId) {
        Document document = campaignService.getDocument(documentId);
        Long owner = document.getCampaign() == null ? null : document.getCampaign().getBeneficiaryId();
        CurrentUser.from(jwt).requireSelfOrAdmin(owner);
        return DocumentResponse.from(document);
    }

    private static List<CampaignResponse> publicViews(List<Campaign> campaigns) {
        return campaigns.stream().map(CampaignResponse::publicView).toList();
    }

    private static PageResponse<CampaignResponse> publicPage(Page<Campaign> campaigns) {
        return PageResponse.of(campaigns.getContent(), campaigns.getNumber(), campaigns.getSize(),
                campaigns.getTotalElements()).map(CampaignResponse::publicView);
    }
}
