package com.microlift.common.security;

/** Names of the claims every MicroLift access token carries, and the default issuer. */
public final class JwtClaims {

    /** List of role names without a prefix, for example {@code ["DONOR"]}. */
    public static final String ROLES = "roles";

    /** KYC status of the user when the token was issued. */
    public static final String KYC = "kyc";

    public static final String DEFAULT_ISSUER = "microlift-auth";

    private JwtClaims() {
    }
}
