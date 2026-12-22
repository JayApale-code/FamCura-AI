package com.famcura.entity;

/**
 * Processing and verification lifecycle for a medical vault document.
 */
public enum DocumentProcessingStatus {
    UPLOADED,
    AI_ANALYZING,
    AI_REVIEW_PENDING,
    VERIFIED,
    AI_UNAVAILABLE,
    AI_FAILED
}
