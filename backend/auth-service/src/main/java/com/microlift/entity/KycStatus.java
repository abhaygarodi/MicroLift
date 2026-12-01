package com.microlift.entity;

import java.util.Arrays;

/** The values the KYC status of a user may take. Stored as text. */
public enum KycStatus {
    PENDING, VERIFIED, REJECTED;

    /** Parses a caller-supplied value, rejecting anything else with a message fit for a 400. */
    public static KycStatus parse(String value) {
        return Arrays.stream(values())
                .filter(status -> status.name().equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Status must be PENDING, VERIFIED or REJECTED"));
    }
}
