package com.microlift.common.events;

/**
 * Names used on the message broker. Services publish facts to one topic exchange; each
 * consumer has its own queue, and a message that keeps failing goes to that queue's
 * dead-letter queue instead of being lost or retried forever.
 */
public final class EventTopics {

    /** The topic exchange every domain event is published to. */
    public static final String EXCHANGE = "microlift.events";

    /** Where rejected messages are routed; each consumer binds its dead-letter queue here. */
    public static final String DEAD_LETTER_EXCHANGE = "microlift.events.dlx";

    public static final String DONATION_CAPTURED = "donation.captured";
    public static final String DONATION_REFUNDED = "donation.refunded";

    /** A payout was transferred to the beneficiary's bank account and its reference recorded. */
    public static final String PAYOUT_PAID = "payout.paid";

    private EventTopics() {
    }
}
