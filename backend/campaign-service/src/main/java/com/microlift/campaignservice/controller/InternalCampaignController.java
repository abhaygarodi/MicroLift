package com.microlift.campaignservice.controller;

import com.microlift.campaignservice.service.CampaignService;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Calls made by other MicroLift services, never by a browser. The gateway does not route
 * {@code /internal/**}, and the caller must still present a valid access token (the donor's,
 * relayed by the donation service).
 *
 * <p>This synchronous funds update is temporary: it is replaced by an outbox and RabbitMQ
 * in the money-path phase (see docs/adr/0004).
 */
@RestController
@RequestMapping("/internal/campaigns")
@Hidden
public class InternalCampaignController {

    private final CampaignService campaignService;

    public InternalCampaignController(CampaignService campaignService) {
        this.campaignService = campaignService;
    }

    @PutMapping("/{id}/funds")
    public void addFunds(@PathVariable Long id,
            @RequestParam @Positive(message = "Amount must be greater than zero") Double amount) {
        campaignService.updateCampaignRaisedAmount(id, amount);
    }
}
