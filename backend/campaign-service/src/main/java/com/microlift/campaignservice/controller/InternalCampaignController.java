package com.microlift.campaignservice.controller;

import com.microlift.campaignservice.dto.DonatableCampaign;
import com.microlift.campaignservice.dto.RaisedTotal;
import com.microlift.campaignservice.funds.RaisedTotals;
import com.microlift.campaignservice.service.CampaignService;
import io.swagger.v3.oas.annotations.Hidden;
import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Calls made by other MicroLift services, never by a browser. The gateway does not route
 * {@code /internal/**}.
 *
 * <p>Two questions are answered here and nothing is changed: may this campaign take a
 * donation (the caller presents the donor's access token, passed on by the donation
 * service), and what do these campaigns show as raised (asked by the nightly
 * reconciliation, which runs for no user and so has no token; the answer holds only
 * numbers the public campaign pages already show). Totals are never changed over HTTP;
 * they follow donation events (see ContributionService).
 */
@RestController
@RequestMapping("/internal/campaigns")
@Hidden
public class InternalCampaignController {

    private final CampaignService campaignService;
    private final RaisedTotals raisedTotals;

    public InternalCampaignController(CampaignService campaignService, RaisedTotals raisedTotals) {
        this.campaignService = campaignService;
        this.raisedTotals = raisedTotals;
    }

    @GetMapping("/raised-totals")
    public List<RaisedTotal> raisedTotals(@RequestParam List<Long> ids) {
        return raisedTotals.of(ids);
    }

    @GetMapping("/{id}")
    public DonatableCampaign getForDonation(@PathVariable Long id) {
        return DonatableCampaign.from(campaignService.getCampaignById(id), LocalDate.now());
    }
}
