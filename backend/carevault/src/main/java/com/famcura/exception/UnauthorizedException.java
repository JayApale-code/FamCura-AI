package com.famcura.exception;

/**
 * Thrown when authentication fails or a token is invalid/expired.
 */
public class UnauthorizedException extends RuntimeException {
    public UnauthorizedException(String message) {
        super(message);
    }
}
