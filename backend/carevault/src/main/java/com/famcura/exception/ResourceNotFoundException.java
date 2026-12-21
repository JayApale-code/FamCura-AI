package com.famcura.exception;

/**
 * Thrown when a requested domain record (user, family profile, document, etc.) does not exist.
 */
public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String message) {
        super(message);
    }
}
