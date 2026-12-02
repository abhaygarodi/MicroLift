package com.microlift.common.security;

/** Names of the claims every MicroLift access token carries, and the default issuer. */
public final class JwtClaims {

    /** List of role names without a prefix, for example {@code ["DONOR"]}. */
    public static final String ROLES = "roles";

    /** KYC status of the user when the token was issued. */
    public static final String KYC = "kyc";

    /**
     * When the token was issued, in milliseconds since the epoch. The standard {@code iat}
     * claim is in whole seconds, which is too coarse to tell a token issued just after a
     * password reset from one issued just before it.
     */
    public static final String ISSUED_AT_MILLIS = "iat_ms";

    public static final String DEFAULT_ISSUER = "microlift-auth";

    private JwtClaims() {
    }
}
