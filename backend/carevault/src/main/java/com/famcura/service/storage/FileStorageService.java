package com.famcura.service.storage;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

/**
 * Storage abstraction for medical documents and prescriptions.
 *
 * Services depend on this interface rather than {@code java.nio.file} directly,
 * making it easy to swap {@link LocalFileStorageService} for AWS S3, Google Cloud
 * Storage, or Azure Blob Storage in the future without changing business logic.
 */
public interface FileStorageService {

    /**
     * Stores an uploaded file under a safe, unique key within the given subdirectory.
     *
     * @param file         uploaded multipart file
     * @param subdirectory logical folder (e.g., "users/1/documents")
     * @return relative storage key to persist in the database
     */
    String store(MultipartFile file, String subdirectory);

    /**
     * Loads a previously stored file as a Spring {@link Resource}.
     */
    Resource load(String storageKey);

    /**
     * Deletes a file if it exists.
     */
    void delete(String storageKey);

    /**
     * Checks whether a file exists for the given storage key.
     */
    boolean exists(String storageKey);
}
