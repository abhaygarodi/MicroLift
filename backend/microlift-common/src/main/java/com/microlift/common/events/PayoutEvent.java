package com.microlift.common.events;

import java.time.Instant;

/**
 * Something that happened to a payout, as other services are told about it. Like a
 * {@link DonationEvent} it carries identifiers, the amount and the campaign's public title,
 * never a name or an email address.
 *
 * @param eventId       unique per event; a consumer uses it to act on each event only once
 * @param type          the routing key it was published with, for example {@code payout.paid}
 * @param amountMinor   the amount in paise
 * @param beneficiaryId the user who was paid
 * @param campaignTitle the campaign's title, or null if it is not known
 * @param bankReference the reference of the bank transfer, which the beneficiary can find on
 *                      their statement
 */
public record PayoutEvent(
        String eventId,
        String type,
        Instant occurredAt,
        Long payoutId,
        Long campaignId,
        long amountMinor,
        String currency,
        Long beneficiaryId,
        String campaignTitle,
        String bankReference) {
}
