package com.microlift.common.events;

import java.time.Instant;

/**
 * Something that happened to a donation, as other services are told about it. It carries
 * identifiers and the amount, and no personal data.
 *
 * @param eventId     unique per event; a consumer uses it to apply each event only once
 * @param type        the routing key it was published with, for example {@code donation.captured}
 * @param amountMinor the amount in paise; always positive, the type says which way it counts
 */
public record DonationEvent(
        String eventId,
        String type,
        Instant occurredAt,
        Long donationId,
        Long campaignId,
        long amountMinor,
        String currency) {
}
