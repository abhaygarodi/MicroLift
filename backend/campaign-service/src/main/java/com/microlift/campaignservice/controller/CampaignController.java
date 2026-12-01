package com.microlift.campaignservice.controller;

import com.microlift.campaignservice.dto.CampaignRequest;
import com.microlift.campaignservice.dto.CampaignResponse;
import com.microlift.campaignservice.dto.DocumentResponse;
import com.microlift.campaignservice.entity.Campaign;
import com.microlift.campaignservice.service.CampaignService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/campaigns")
@Tag(name = "Campaigns", description = "Fundraising campaigns and their documents")
public class CampaignController {

    private final CampaignService campaignService;

    public CampaignController(CampaignService campaignService) {
        this.campaignService = campaignService;
    }

    @PostMapping
    @Operation(summary = "Create a campaign; it starts as PENDING until an administrator approves it")
    public CampaignResponse createCampaign(@Valid @RequestBody CampaignRequest request) {
        return CampaignResponse.from(campaignService.createCampaign(request));
    }

    @GetMapping("/active")
    @Operation(summary = "List campaigns that are open for donations")
    public List<CampaignResponse> getAllActiveCampaigns() {
        return toResponses(campaignService.getAllActiveCampaigns());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Read a campaign")
    public CampaignResponse getCampaignById(@PathVariable Long id) {
        return CampaignResponse.from(campaignService.getCampaignById(id));
    }

    @GetMapping("/beneficiary/{beneficiaryId}")
    @Operation(summary = "List the campaigns of a beneficiary")
    public List<CampaignResponse> getCampaignsByBeneficiary(@PathVariable Long beneficiaryId) {
        return toResponses(campaignService.getCampaignsByBeneficiary(beneficiaryId));
    }

    @GetMapping("/pending")
    @Operation(summary = "List campaigns waiting for approval")
    public List<CampaignResponse> getPendingCampaigns() {
        return toResponses(campaignService.getPendingCampaigns());
    }

    @GetMapping("/completed")
    @Operation(summary = "List campaigns that reached their goal")
    public List<CampaignResponse> getCompletedCampaigns() {
        return toResponses(campaignService.getCompletedCampaigns());
    }

    @PostMapping("/{id}/verify")
    @Operation(summary = "Set the status of a campaign: PENDING, ACTIVE, COMPLETED or REJECTED")
    public CampaignResponse verifyCampaign(@PathVariable Long id, @RequestParam String status) {
        return CampaignResponse.from(campaignService.verifyCampaign(id, status));
    }

    @PutMapping("/{id}/add-funds")
    @Operation(summary = "Add a donated amount to the campaign total (called by the donation service)")
    public void addFunds(@PathVariable Long id,
            @RequestParam @Positive(message = "Amount must be greater than zero") Double amount) {
        campaignService.updateCampaignRaisedAmount(id, amount);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a campaign")
    public void deleteCampaign(@PathVariable Long id) {
        campaignService.deleteCampaign(id);
    }

    @PostMapping(value = "/{id}/upload-document", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Attach a document to a campaign")
    public CampaignResponse uploadDocument(
            @PathVariable Long id,
            @RequestParam @NotBlank(message = "Document type is required") String documentType,
            @RequestParam MultipartFile file) {
        return CampaignResponse.from(campaignService.uploadDocument(id, documentType, file));
    }

    @GetMapping("/documents/{documentId}")
    @Operation(summary = "Read a campaign document record")
    public DocumentResponse getDocument(@PathVariable Long documentId) {
        return DocumentResponse.from(campaignService.getDocument(documentId));
    }

    private static List<CampaignResponse> toResponses(List<Campaign> campaigns) {
        return campaigns.stream().map(CampaignResponse::from).toList();
    }
}
