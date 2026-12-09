package com.microlift.campaignservice.repository;

import com.microlift.campaignservice.entity.Campaign;

/** The number of campaigns with one status and category, and the money they raised. */
public record CampaignTotals(Campaign.Status status, Campaign.Category category, Long campaigns, Long raisedMinor) {
}
