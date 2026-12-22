package com.famcura.entity;

/**
 * Type of contextual health summary generated from actual FamCura records.
 */
public enum SummaryType {
    COMPREHENSIVE("Comprehensive Health Summary"),
    RECENT_CHANGES("What Changed Recently"),
    DOCTOR_VISIT_PREP("Doctor Visit Preparation"),
    MEDICATION_REVIEW("Medication & Adherence Review"),
    LAB_TRENDS("Compatible Lab Trends");

    private final String label;

    SummaryType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
