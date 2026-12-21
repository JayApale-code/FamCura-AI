package com.famcura.service.storage;

import com.famcura.config.AppProperties;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalFileStorageServiceTest {

    @TempDir
    Path tempDir;

    private LocalFileStorageService storageService;

    @BeforeEach
    void setUp() {
        AppProperties properties = new AppProperties();
        properties.getStorage().setLocalDir(tempDir.toString());
        storageService = new LocalFileStorageService(properties);
    }

    @Test
    void storeLoadAndDeletePdfSuccessfully() throws Exception {
        byte[] content = "sample-prescription-bytes".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile(
                "file", "prescription.pdf", "application/pdf", content
        );

        String key = storageService.store(file, "users/1/documents");

        assertThat(key).startsWith("users/1/documents/").endsWith(".pdf");
        assertThat(storageService.exists(key)).isTrue();

        Resource loaded = storageService.load(key);
        assertThat(loaded.getContentAsByteArray()).isEqualTo(content);

        storageService.delete(key);
        assertThat(storageService.exists(key)).isFalse();
    }

    @Test
    void rejectUnsupportedExtension() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "malware.exe", "application/octet-stream", "bad".getBytes(StandardCharsets.UTF_8)
        );

        assertThatThrownBy(() -> storageService.store(file, "users/1"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Unsupported file type");
    }

    @Test
    void rejectEmptyFile() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "empty.pdf", "application/pdf", new byte[0]
        );

        assertThatThrownBy(() -> storageService.store(file, "users/1"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("empty");
    }

    @Test
    void rejectPathTraversalOnLoadAndSubdirectory() {
        assertThatThrownBy(() -> storageService.load("../../Windows/win.ini"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Invalid storage path");

        MockMultipartFile file = new MockMultipartFile(
                "file", "scan.png", "image/png", "img".getBytes(StandardCharsets.UTF_8)
        );
        assertThatThrownBy(() -> storageService.store(file, "../escape"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Invalid storage subdirectory");
    }

    @Test
    void loadMissingFileThrowsNotFound() {
        assertThatThrownBy(() -> storageService.load("users/999/nonexistent.pdf"))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
