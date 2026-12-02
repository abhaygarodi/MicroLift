package com.microlift.campaignservice.controller;

import com.microlift.campaignservice.dto.DonatableCampaign;
import com.microlift.campaignservice.service.CampaignService;
import io.swagger.v3.oas.annotations.Hidden;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Calls made by other MicroLift services, never by a browser. The gateway does not route
 * {@code /internal/**}, and the caller must still present a valid access token (the
 * donor's, passed on by the donation service).
 *
 * <p>The only call left is a question: may this campaign take a donation? Totals are no
 * longer changed over HTTP; they follow donation events (see ContributionService).
 */
@RestController
@RequestMapping("/internal/campaigns")
@Hidden
public class InternalCampaignController {

    private final CampaignService campaignService;

    public InternalCampaignController(CampaignService campaignService) {
        this.campaignService = campaignService;
    }

    @GetMapping("/{id}")
    public DonatableCampaign getForDonation(@PathVariable Long id) {
        return DonatableCampaign.from(campaignService.getCampaignById(id), LocalDate.now());
    }
}
