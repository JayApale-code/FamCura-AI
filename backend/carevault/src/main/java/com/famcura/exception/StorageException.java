package com.famcura.exception;

/**
 * Thrown when storing, reading, or deleting a file fails.
 */
public class StorageException extends RuntimeException {
    public StorageException(String message) {
        super(message);
    }

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
