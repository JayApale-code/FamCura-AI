package com.famcura.service.vault;

import com.famcura.exception.BadRequestException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Validates uploaded medical documents before they reach storage.
 * Checks extension allow-list, configurable size limit, AND real file magic bytes
 * so disguised executables/HTML files cannot masquerade as PDFs or images.
 */
@Component
public class MedicalFileValidator {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "jpg", "jpeg", "png");
    private static final Map<String, String> EXTENSION_TO_MIME = Map.of(
            "pdf", "application/pdf",
            "jpg", "image/jpeg",
            "jpeg", "image/jpeg",
            "png", "image/png"
    );

    private final long maxFileSizeBytes;

    public MedicalFileValidator(
            @Value("${spring.servlet.multipart.max-file-size:10MB}") DataSize maxFileSize
    ) {
        this.maxFileSizeBytes = maxFileSize.toBytes();
    }

    public long getMaxFileSizeBytes() {
        return maxFileSizeBytes;
    }

    public ValidatedFile validateAndFingerprint(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Please select a medical document file to upload.");
        }
        if (file.getSize() > maxFileSizeBytes) {
            long maxMb = Math.max(1L, maxFileSizeBytes / (1024L * 1024L));
            throw new BadRequestException("File exceeds the maximum allowed size of " + maxMb + " MB.");
        }

        String sanitizedName = sanitizeDisplayFilename(file.getOriginalFilename());
        String extension = extractExtension(sanitizedName);
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new BadRequestException(
                    "Unsupported file type. Allowed formats: PDF, JPG, JPEG, and PNG."
            );
        }

        byte[] header = new byte[8];
        int headerRead = 0;
        String sha256Hex;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream raw = file.getInputStream();
                 DigestInputStream dis = new DigestInputStream(raw, digest)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = dis.read(buffer)) != -1) {
                    if (headerRead < header.length) {
                        int copyLen = Math.min(read, header.length - headerRead);
                        System.arraycopy(buffer, 0, header, headerRead, copyLen);
                        headerRead += copyLen;
                    }
                }
            }
            sha256Hex = HexFormat.of().formatHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException ex) {
            throw new BadRequestException("Could not read and verify the uploaded file.");
        }

        if (!matchesMagicBytes(extension, header, headerRead)) {
            throw new BadRequestException(
                    "File content does not match its extension. Please upload a valid PDF, JPG, JPEG, or PNG file."
            );
        }

        String canonicalMime = EXTENSION_TO_MIME.get(extension);
        return new ValidatedFile(sanitizedName, extension, canonicalMime, file.getSize(), sha256Hex);
    }

    private boolean matchesMagicBytes(String extension, byte[] header, int len) {
        return switch (extension) {
            case "pdf" -> len >= 5
                    && header[0] == 0x25 // %
                    && header[1] == 0x50 // P
                    && header[2] == 0x44 // D
                    && header[3] == 0x46 // F
                    && header[4] == 0x2D; // -
            case "jpg", "jpeg" -> len >= 3
                    && (header[0] & 0xFF) == 0xFF
                    && (header[1] & 0xFF) == 0xD8
                    && (header[2] & 0xFF) == 0xFF;
            case "png" -> len >= 8
                    && (header[0] & 0xFF) == 0x89
                    && header[1] == 0x50
                    && header[2] == 0x4E
                    && header[3] == 0x47
                    && header[4] == 0x0D
                    && header[5] == 0x0A
                    && header[6] == 0x1A
                    && header[7] == 0x0A;
            default -> false;
        };
    }

    public String sanitizeDisplayFilename(String originalFilename) {
        String candidate = StringUtils.hasText(originalFilename) ? originalFilename : "document";
        // Strip any path components from Windows or Unix clients
        int slash = Math.max(candidate.lastIndexOf('/'), candidate.lastIndexOf('\\'));
        if (slash >= 0 && slash < candidate.length() - 1) {
            candidate = candidate.substring(slash + 1);
        }
        candidate = candidate.replaceAll("[\\r\\n\\t\\p{Cntrl}]", "").trim();
        if (candidate.isEmpty()) {
            candidate = "document";
        }
        if (candidate.length() > 240) {
            String ext = extractExtension(candidate);
            String base = candidate.substring(0, 230);
            candidate = ext.isEmpty() ? base : base + "." + ext;
        }
        return candidate;
    }

    private String extractExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public record ValidatedFile(
            String sanitizedFilename,
            String extension,
            String contentType,
            long sizeBytes,
            String sha256Hash
    ) {
    }
}
