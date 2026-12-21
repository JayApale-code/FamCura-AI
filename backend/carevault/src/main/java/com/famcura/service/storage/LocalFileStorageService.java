package com.famcura.service.storage;

import com.famcura.config.AppProperties;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.exception.StorageException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.UUID;

/**
 * Local filesystem implementation of {@link FileStorageService}.
 *
 * Security measures built in:
 * - Restricts uploads to safe medical document extensions.
 * - Uses UUID-based stored filenames (never trusts user-supplied names directly).
 * - Resolves, normalizes, and verifies every path stays inside the configured root
 *   directory to prevent path-traversal attacks (e.g. {@code ../../etc/passwd}).
 */
@Slf4j
@Service
public class LocalFileStorageService implements FileStorageService {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            "pdf", "png", "jpg", "jpeg", "webp"
    );

    private final Path rootLocation;

    public LocalFileStorageService(AppProperties appProperties) {
        this.rootLocation = Paths.get(appProperties.getStorage().getLocalDir())
                .toAbsolutePath()
                .normalize();
        initRootDirectory();
    }

    private void initRootDirectory() {
        try {
            Files.createDirectories(rootLocation);
        } catch (IOException ex) {
            throw new StorageException("Could not initialize local storage directory", ex);
        }
    }

    @Override
    public String store(MultipartFile file, String subdirectory) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Cannot store an empty file");
        }

        String originalFilename = StringUtils.cleanPath(
                file.getOriginalFilename() == null ? "document" : file.getOriginalFilename()
        );
        String extension = extractExtension(originalFilename);
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new BadRequestException(
                    "Unsupported file type. Allowed types: " + String.join(", ", ALLOWED_EXTENSIONS)
            );
        }

        String safeSubdir = sanitizeSubdirectory(subdirectory);
        String storedFilename = UUID.randomUUID() + "." + extension;
        String storageKey = safeSubdir.isEmpty() ? storedFilename : safeSubdir + "/" + storedFilename;

        Path destinationFile = resolveAndVerifyPath(storageKey);

        try {
            Files.createDirectories(destinationFile.getParent());
            try (InputStream inputStream = file.getInputStream()) {
                Files.copy(inputStream, destinationFile, StandardCopyOption.REPLACE_EXISTING);
            }
            log.debug("Stored file successfully under key={}", storageKey);
            return storageKey;
        } catch (IOException ex) {
            throw new StorageException("Failed to store file", ex);
        }
    }

    @Override
    public Resource load(String storageKey) {
        Path filePath = resolveAndVerifyPath(storageKey);
        if (!Files.exists(filePath) || !Files.isRegularFile(filePath)) {
            throw new ResourceNotFoundException("Stored document not found");
        }
        try {
            Resource resource = new UrlResource(filePath.toUri());
            if (resource.exists() && resource.isReadable()) {
                return resource;
            }
            throw new ResourceNotFoundException("Stored document is not readable");
        } catch (MalformedURLException ex) {
            throw new StorageException("Invalid storage path", ex);
        }
    }

    @Override
    public void delete(String storageKey) {
        Path filePath = resolveAndVerifyPath(storageKey);
        try {
            Files.deleteIfExists(filePath);
        } catch (IOException ex) {
            throw new StorageException("Failed to delete file", ex);
        }
    }

    @Override
    public boolean exists(String storageKey) {
        Path filePath = resolveAndVerifyPath(storageKey);
        return Files.exists(filePath) && Files.isRegularFile(filePath);
    }

    private Path resolveAndVerifyPath(String storageKey) {
        if (!StringUtils.hasText(storageKey)) {
            throw new BadRequestException("Storage key must not be empty");
        }
        Path resolved = rootLocation.resolve(storageKey).normalize();
        if (!resolved.startsWith(rootLocation)) {
            throw new BadRequestException("Invalid storage path detected");
        }
        return resolved;
    }

    private String sanitizeSubdirectory(String subdirectory) {
        if (!StringUtils.hasText(subdirectory)) {
            return "";
        }
        String normalized = subdirectory.replace('\\', '/').replaceAll("^/+|/+$", "");
        if (normalized.contains("..")) {
            throw new BadRequestException("Invalid storage subdirectory");
        }
        return normalized;
    }

    private String extractExtension(String filename) {
        int dotIndex = filename.lastIndexOf('.');
        if (dotIndex < 0 || dotIndex == filename.length() - 1) {
            return "";
        }
        return filename.substring(dotIndex + 1).toLowerCase();
    }
}
