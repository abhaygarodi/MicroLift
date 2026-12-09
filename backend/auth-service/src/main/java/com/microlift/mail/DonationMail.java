package com.microlift.mail;

/**
 * A request to send one email about a donation. Published inside the transaction that
 * recorded the event as handled and sent only after that transaction commits.
 *
 * @param donorName the donor's name for the beneficiary's email, or null if the donor is
 *                  anonymous or the email does not name them
 */
public record DonationMail(Kind kind, String toAddress, String fullName, long amountMinor, String currency,
        String campaignTitle, Long donationId, String donorName) {

    /** Which email to send. */
    public enum Kind {
        /** To the donor: thank you, here is what we received. */
        DONATION_RECEIPT,
        /** To the beneficiary: your campaign received a donation. */
        DONATION_RECEIVED,
        /** To the donor: your donation was refunded. */
        REFUND_CONFIRMATION,
        /** To the beneficiary: a donation to your campaign was refunded, and its total went down. */
        REFUND_NOTICE
    }

    /** Never print the address or the names. */
    @Override
    public String toString() {
        return "DonationMail[kind=" + kind + ", donationId=" + donationId + "]";
    }
}
