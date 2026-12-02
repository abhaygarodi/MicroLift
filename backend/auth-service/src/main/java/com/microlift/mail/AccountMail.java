package com.microlift.mail;

/**
 * A request to send one account email. Published as an event inside the transaction that
 * caused it and sent only after that transaction commits.
 */
public record AccountMail(Kind kind, String toAddress, String fullName, String token) {

    /** Which email to send. */
    public enum Kind {
        VERIFY_EMAIL, RESET_PASSWORD, PASSWORD_CHANGED, ADMIN_INVITE
    }

    /** Never print the token or the address. */
    @Override
    public String toString() {
        return "AccountMail[kind=" + kind + "]";
    }
}
