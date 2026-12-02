package com.microlift.security;

/**
 * An emailed link was not recognised, was already used or has expired. Answered with 400,
 * with one message for all three so nothing is revealed about why.
 */
public class InvalidLinkException extends IllegalArgumentException {

    public InvalidLinkException() {
        super("This link is not valid or has expired. Request a new one.");
    }
}
