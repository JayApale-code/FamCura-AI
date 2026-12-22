package com.famcura.service.vault;

import com.famcura.dto.vault.ConfirmAiExtractionRequest;
import com.famcura.dto.vault.LabComparisonSeries;
import com.famcura.dto.vault.UpdateDocumentMetadataRequest;
import com.famcura.entity.DocumentCategory;
import com.famcura.entity.DocumentProcessingStatus;
import com.famcura.entity.FamilyMember;
import com.famcura.entity.MedicalDocument;
import com.famcura.entity.Relationship;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.entity.VaultAuditAction;
import com.famcura.exception.ConflictException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.MedicalDocumentRepository;
import com.famcura.repository.UserRepository;
import com.famcura.service.storage.FileStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.unit.DataSize;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MedicalVaultServiceTest {

    private static final byte[] VALID_PDF = "%PDF-1.4\nSample Report\n".getBytes();

    @Mock
    private MedicalDocumentRepository documentRepository;
    @Mock
    private FamilyMemberRepository familyMemberRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private FileStorageService fileStorageService;
    @Mock
    private MedicalVaultAuditService auditService;
    @Mock
    private GeminiDocumentAnalysisService geminiService;

    private MedicalVaultService service;

    private User owner;
    private FamilyMember member;

    @BeforeEach
    void setUp() {
        MedicalFileValidator validator = new MedicalFileValidator(DataSize.ofMegabytes(10));
        service = new MedicalVaultService(
                documentRepository,
                familyMemberRepository,
                userRepository,
                fileStorageService,
                validator,
                auditService,
                geminiService,
                JsonMapper.builder().build()
        );

        owner = User.builder()
                .fullName("Asha Rao")
                .email("asha@example.com")
                .passwordHash("hashed")
                .role(Role.USER)
                .build();
        owner.setId(7L);

        member = FamilyMember.builder()
                .user(owner)
                .fullName("Meera Rao")
                .relationship(Relationship.MOTHER)
                .active(true)
                .build();
        member.setId(101L);
    }

    private MedicalDocument sampleDoc(Long id, String storageKey) {
        MedicalDocument doc = MedicalDocument.builder()
                .user(owner)
                .familyMember(member)
                .title("Blood Test")
                .originalFilename("blood.pdf")
                .storageKey(storageKey)
                .contentType("application/pdf")
                .fileSizeBytes(VALID_PDF.length)
                .sha256Hash("abc")
                .category(DocumentCategory.BLOOD_TEST_REPORT)
                .documentDate(LocalDate.of(2026, 3, 15))
                .processingStatus(DocumentProcessingStatus.UPLOADED)
                .build();
        doc.setId(id);
        doc.setCreatedAt(Instant.now());
        return doc;
    }

    @Test
    void uploadStoresFileAndPersistsMetadataAndAudit() {
        MockMultipartFile file = new MockMultipartFile("file", "blood-test.pdf", "application/pdf", VALID_PDF);
        when(userRepository.findById(7L)).thenReturn(Optional.of(owner));
        when(familyMemberRepository.findByIdAndUserIdAndActiveTrue(101L, 7L)).thenReturn(Optional.of(member));
        when(documentRepository.findFirstByUserIdAndSha256Hash(eq(7L), any())).thenReturn(Optional.empty());
        when(fileStorageService.store(file, "users/7/medical-vault")).thenReturn("users/7/medical-vault/uuid.pdf");
        when(documentRepository.save(any(MedicalDocument.class))).thenAnswer(inv -> {
            MedicalDocument d = inv.getArgument(0);
            d.setId(55L);
            return d;
        });

        var res = service.upload(7L, file, "Annual Blood Test", 101L, DocumentCategory.BLOOD_TEST_REPORT,
                "Dr. Mehta", "City Lab", LocalDate.of(2026, 4, 1), null, "Fasting sample", "blood, annual", false);

        assertThat(res.id()).isEqualTo(55L);
        assertThat(res.familyMemberName()).isEqualTo("Meera Rao");
        assertThat(res.category()).isEqualTo(DocumentCategory.BLOOD_TEST_REPORT);
        assertThat(res.tags()).containsExactly("blood", "annual");
        verify(auditService).record(eq(7L), eq(55L), eq(VaultAuditAction.UPLOAD), eq("SUCCESS"), any());
    }

    @Test
    void uploadRejectsDuplicateWhenNotAllowed() {
        MockMultipartFile file = new MockMultipartFile("file", "blood.pdf", "application/pdf", VALID_PDF);
        when(userRepository.findById(7L)).thenReturn(Optional.of(owner));
        when(documentRepository.findFirstByUserIdAndSha256Hash(eq(7L), any()))
                .thenReturn(Optional.of(sampleDoc(10L, "users/7/medical-vault/old.pdf")));

        assertThatThrownBy(() -> service.upload(7L, file, "Dup", null, DocumentCategory.BLOOD_TEST_REPORT,
                null, null, null, null, null, null, false))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void uploadRejectsForeignFamilyMemberId() {
        MockMultipartFile file = new MockMultipartFile("file", "blood.pdf", "application/pdf", VALID_PDF);
        when(userRepository.findById(7L)).thenReturn(Optional.of(owner));
        when(familyMemberRepository.findByIdAndUserIdAndActiveTrue(999L, 7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.upload(7L, file, "Doc", 999L, DocumentCategory.OTHER,
                null, null, null, null, null, null, false))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Family member not found");
    }

    @Test
    void getByIdAndUpdateRejectAnotherUsersDocument() {
        when(documentRepository.findByIdAndUserId(777L, 7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getById(7L, 777L))
                .isInstanceOf(ResourceNotFoundException.class);

        UpdateDocumentMetadataRequest updateReq = new UpdateDocumentMetadataRequest(
                "Hacked", null, false, DocumentCategory.OTHER, null, null, null, null, null, null
        );
        assertThatThrownBy(() -> service.updateMetadata(7L, 777L, updateReq))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deleteRemovesBothDatabaseRecordAndStoredFile() {
        MedicalDocument doc = sampleDoc(55L, "users/7/medical-vault/uuid.pdf");
        when(documentRepository.findByIdAndUserId(55L, 7L)).thenReturn(Optional.of(doc));

        service.delete(7L, 55L);

        verify(documentRepository).delete(doc);
        verify(fileStorageService).delete("users/7/medical-vault/uuid.pdf");
        verify(auditService).record(eq(7L), eq(55L), eq(VaultAuditAction.DELETE), eq("SUCCESS"), any());
    }

    @Test
    void analyzeWithAiGracefullyReportsUnavailableWithoutFakingResults() {
        MedicalDocument doc = sampleDoc(55L, "users/7/medical-vault/uuid.pdf");
        when(documentRepository.findByIdAndUserId(55L, 7L)).thenReturn(Optional.of(doc));
        when(geminiService.isConfigured()).thenReturn(false);

        var res = service.analyzeWithAi(7L, 55L);

        assertThat(res.status()).isEqualTo(DocumentProcessingStatus.AI_UNAVAILABLE);
        assertThat(res.aiConfigured()).isFalse();
        assertThat(doc.getAiSummary()).isNull();
        assertThat(doc.getAiExtractedJson()).isNull();
        assertThat(doc.getVerifiedExtractedJson()).isNull();
        verify(auditService).record(eq(7L), eq(55L), eq(VaultAuditAction.AI_ANALYZE_UNAVAILABLE), eq("SKIPPED"), any());
    }

    @Test
    void analyzeWithAiStoresSuggestionSeparatelyFromVerifiedData() {
        MedicalDocument doc = sampleDoc(55L, "users/7/medical-vault/uuid.pdf");
        when(documentRepository.findByIdAndUserId(55L, 7L)).thenReturn(Optional.of(doc));
        when(geminiService.isConfigured()).thenReturn(true);
        when(fileStorageService.load("users/7/medical-vault/uuid.pdf")).thenReturn(new ByteArrayResource(VALID_PDF));
        when(geminiService.analyzeDocument(any(), eq("application/pdf"))).thenReturn(
                GeminiDocumentAnalysisService.AnalysisOutcome.success(
                        "gemini-2.5-flash",
                        "Plain summary",
                        "{\"documentType\":\"Blood Test\",\"labResults\":[]}"
                )
        );
        when(documentRepository.save(any(MedicalDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        var res = service.analyzeWithAi(7L, 55L);

        assertThat(res.status()).isEqualTo(DocumentProcessingStatus.AI_REVIEW_PENDING);
        assertThat(doc.getAiSummary()).isEqualTo("Plain summary");
        assertThat(doc.getVerifiedExtractedJson()).isNull();

        ConfirmAiExtractionRequest confirm = new ConfirmAiExtractionRequest(
                "{\"documentType\":\"Blood Test\",\"labResults\":[]}",
                "Reviewed summary",
                true,
                DocumentCategory.BLOOD_TEST_REPORT,
                "Dr. Rao",
                "Care Lab",
                LocalDate.of(2026, 3, 15),
                null
        );
        var confirmed = service.confirmAiExtraction(7L, 55L, confirm);
        assertThat(confirmed.processingStatus()).isEqualTo(DocumentProcessingStatus.VERIFIED);
        assertThat(confirmed.verifiedExtractedJson()).isNotBlank();
        assertThat(confirmed.doctorName()).isEqualTo("Dr. Rao");
    }

    @Test
    void labComparisonsOnlyGroupExactMatchingTestNameAndUnit() {
        MedicalDocument d1 = sampleDoc(1L, "k1");
        d1.setDocumentDate(LocalDate.of(2026, 1, 10));
        d1.setVerifiedExtractedJson("{\"labResults\":[{\"testName\":\"Hemoglobin\",\"numericValue\":12.1,\"value\":\"12.1\",\"unit\":\"g/dL\",\"flag\":\"NORMAL\"},{\"testName\":\"Glucose\",\"numericValue\":5.5,\"unit\":\"mmol/L\"}]}");

        MedicalDocument d2 = sampleDoc(2L, "k2");
        d2.setDocumentDate(LocalDate.of(2026, 4, 10));
        d2.setVerifiedExtractedJson("{\"labResults\":[{\"testName\":\"hemoglobin\",\"numericValue\":13.2,\"value\":\"13.2\",\"unit\":\"g/dL\",\"flag\":\"NORMAL\"},{\"testName\":\"Glucose\",\"numericValue\":99,\"unit\":\"mg/dL\"}]}");

        when(documentRepository.findAllByUserIdOrderByDocumentDateDescCreatedAtDesc(7L))
                .thenReturn(List.of(d2, d1));

        List<LabComparisonSeries> comparisons = service.getLabComparisons(7L, "all");

        assertThat(comparisons).hasSize(1);
        assertThat(comparisons.get(0).testName()).isEqualToIgnoringCase("Hemoglobin");
        assertThat(comparisons.get(0).unit()).isEqualTo("g/dL");
        assertThat(comparisons.get(0).measurements()).hasSize(2);
    }
}
