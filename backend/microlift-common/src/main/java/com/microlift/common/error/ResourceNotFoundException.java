package com.microlift.common.error;

/** The requested resource does not exist. Reported to the caller as HTTP 404. */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
