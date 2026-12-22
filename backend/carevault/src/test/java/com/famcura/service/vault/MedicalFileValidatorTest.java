package com.famcura.service.vault;

import com.famcura.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.unit.DataSize;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MedicalFileValidatorTest {

    private static final byte[] VALID_PDF = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n".getBytes();
    private static final byte[] VALID_JPEG = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10};
    private static final byte[] VALID_PNG = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00};

    private final MedicalFileValidator validator = new MedicalFileValidator(DataSize.ofMegabytes(10));

    @Test
    void acceptsValidPdfJpegAndPngWithMatchingMagicBytes() {
        var pdf = validator.validateAndFingerprint(
                new MockMultipartFile("file", "lab-report.pdf", "application/pdf", VALID_PDF)
        );
        assertThat(pdf.contentType()).isEqualTo("application/pdf");
        assertThat(pdf.sha256Hash()).hasSize(64);

        var jpg = validator.validateAndFingerprint(
                new MockMultipartFile("file", "xray.jpg", "image/jpeg", VALID_JPEG)
        );
        assertThat(jpg.contentType()).isEqualTo("image/jpeg");

        var png = validator.validateAndFingerprint(
                new MockMultipartFile("file", "rx.png", "image/png", VALID_PNG)
        );
        assertThat(png.contentType()).isEqualTo("image/png");
    }

    @Test
    void rejectsUnsupportedExtensionsAndSpoofedContent() {
        var exe = new MockMultipartFile("file", "virus.exe", "application/octet-stream", "MZ".getBytes());
        assertThatThrownBy(() -> validator.validateAndFingerprint(exe))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Unsupported file type");

        var spoofedPdf = new MockMultipartFile("file", "fake.pdf", "application/pdf", "<html>not pdf</html>".getBytes());
        assertThatThrownBy(() -> validator.validateAndFingerprint(spoofedPdf))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("does not match its extension");
    }

    @Test
    void rejectsEmptyAndOversizedFiles() {
        var empty = new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0]);
        assertThatThrownBy(() -> validator.validateAndFingerprint(empty))
                .isInstanceOf(BadRequestException.class);

        MedicalFileValidator smallValidator = new MedicalFileValidator(DataSize.ofKilobytes(1));
        byte[] big = new byte[2048];
        System.arraycopy(VALID_PDF, 0, big, 0, VALID_PDF.length);
        var tooBig = new MockMultipartFile("file", "big.pdf", "application/pdf", big);
        assertThatThrownBy(() -> smallValidator.validateAndFingerprint(tooBig))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("maximum allowed size");
    }

    @Test
    void sanitizesPathComponentsInDisplayFilename() {
        assertThat(validator.sanitizeDisplayFilename("..\\..\\secret\\report.pdf")).isEqualTo("report.pdf");
        assertThat(validator.sanitizeDisplayFilename("/etc/passwd/rx.png")).isEqualTo("rx.png");
    }
}
