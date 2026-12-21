package com.famcura.exception;

/**
 * Thrown when attempting to create a resource that conflicts with existing state
 * (for example, registering an email address that is already in use).
 */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
