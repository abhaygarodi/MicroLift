package com.microlift.mail;

/**
 * A request to tell a beneficiary that money from their campaign was transferred to their
 * bank account. Published inside the transaction that recorded the event as handled and
 * sent only after that transaction commits.
 *
 * @param campaignTitle the campaign's title, or null if it is not known
 * @param bankReference the bank's reference for the transfer
 */
public record PayoutMail(String toAddress, String fullName, long amountMinor, String currency, String campaignTitle,
        Long payoutId, String bankReference) {

    /** Never print the address, the name or the bank reference. */
    @Override
    public String toString() {
        return "PayoutMail[payoutId=" + payoutId + "]";
    }
}
