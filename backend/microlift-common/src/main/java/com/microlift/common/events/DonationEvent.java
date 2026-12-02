package com.microlift.common.events;

import java.time.Instant;

/**
 * Something that happened to a donation, as other services are told about it. It carries
 * identifiers, the amount and the campaign's public title; never a name, an email address
 * or anything about the payment instrument.
 *
 * <p>The last four fields were added later and may be absent on older events.
 *
 * @param eventId       unique per event; a consumer uses it to apply each event only once
 * @param type          the routing key it was published with, for example {@code donation.captured}
 * @param amountMinor   the amount in paise; always positive, the type says which way it counts
 * @param donorId       the user who gave
 * @param beneficiaryId the user the campaign belongs to
 * @param campaignTitle the campaign's title when the donation was started
 * @param anonymous     whether the donor asked not to be named to others
 */
public record DonationEvent(
        String eventId,
        String type,
        Instant occurredAt,
        Long donationId,
        Long campaignId,
        long amountMinor,
        String currency,
        Long donorId,
        Long beneficiaryId,
        String campaignTitle,
        Boolean anonymous) {

    /** An event that says only what happened to the money. */
    public DonationEvent(String eventId, String type, Instant occurredAt, Long donationId, Long campaignId,
            long amountMinor, String currency) {
        this(eventId, type, occurredAt, donationId, campaignId, amountMinor, currency, null, null, null, null);
    }
}
