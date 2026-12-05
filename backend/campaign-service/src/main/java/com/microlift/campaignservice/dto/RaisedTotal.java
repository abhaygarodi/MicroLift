package com.microlift.campaignservice.dto;

/**
 * What a campaign shows as raised, next to the sum of the donation events applied to it
 * (captured less refunded). The two are equal unless something went wrong; the donation
 * service compares both with its ledger every night.
 */
public record RaisedTotal(long campaignId, long raisedMinor, long appliedMinor) {
}
