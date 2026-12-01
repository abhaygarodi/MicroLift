package com.microlift.common.error;

/** The request cannot be applied to the resource in its current state. Reported as HTTP 409. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
