package com.famcura.exception;

/**
 * Thrown when a client request violates business rules or contains invalid input.
 */
public class BadRequestException extends RuntimeException {
    public BadRequestException(String message) {
        super(message);
    }
}
