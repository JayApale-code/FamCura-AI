package com.famcura.entity;

/**
 * Lifecycle status of a medication record.
 * Historical dose records are preserved across all statuses.
 */
public enum MedicationStatus {
    ACTIVE("Active"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    ARCHIVED("Archived");

    private final String label;

    MedicationStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
