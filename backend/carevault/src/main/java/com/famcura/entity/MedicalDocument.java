package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Stores metadata, storage key references, and AI/user-verified structured summaries
 * for a medical document uploaded to FamCura AI.
 *
 * Original binary document contents are NEVER stored in MySQL; they are stored
 * through {@link com.famcura.service.storage.FileStorageService}.
 */
@Entity
@Table(
        name = "medical_documents",
        indexes = {
                @Index(name = "idx_med_docs_user_created", columnList = "user_id, created_at"),
                @Index(name = "idx_med_docs_user_member", columnList = "user_id, family_member_id"),
                @Index(name = "idx_med_docs_user_category", columnList = "user_id, category"),
                @Index(name = "idx_med_docs_user_date", columnList = "user_id, document_date"),
                @Index(name = "idx_med_docs_user_hash", columnList = "user_id, sha256_hash")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MedicalDocument extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /**
     * Null indicates the document belongs to the account holder ("My Medical Records").
     * Non-null references an active {@link FamilyMember} owned by the same {@link User}.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "family_member_id")
    private FamilyMember familyMember;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Column(name = "storage_key", nullable = false, unique = true, length = 500)
    private String storageKey;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "file_size_bytes", nullable = false)
    private long fileSizeBytes;

    @Column(name = "sha256_hash", nullable = false, length = 64)
    private String sha256Hash;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 40)
    @Builder.Default
    private DocumentCategory category = DocumentCategory.OTHER;

    @Column(name = "doctor_name", length = 150)
    private String doctorName;

    @Column(name = "facility_name", length = 180)
    private String facilityName;

    @Column(name = "document_date")
    private LocalDate documentDate;

    @Column(name = "diagnosis", length = 500)
    private String diagnosis;

    @Column(name = "notes", columnDefinition = "MEDIUMTEXT")
    private String notes;

    @Column(name = "tags", length = 500)
    private String tags;

    @Enumerated(EnumType.STRING)
    @Column(name = "processing_status", nullable = false, length = 30)
    @Builder.Default
    private DocumentProcessingStatus processingStatus = DocumentProcessingStatus.UPLOADED;

    @Column(name = "ai_summary", columnDefinition = "MEDIUMTEXT")
    private String aiSummary;

    @Column(name = "ai_extracted_json", columnDefinition = "MEDIUMTEXT")
    private String aiExtractedJson;

    @Column(name = "verified_extracted_json", columnDefinition = "MEDIUMTEXT")
    private String verifiedExtractedJson;

    @Column(name = "ai_model_used", length = 80)
    private String aiModelUsed;

    @Column(name = "ai_analyzed_at")
    private Instant aiAnalyzedAt;

    @Column(name = "user_verified_at")
    private Instant userVerifiedAt;
}
