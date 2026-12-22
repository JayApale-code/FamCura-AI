package com.famcura.entity;

/**
 * Recurring administration frequency configured explicitly by the user from their prescription.
 */
public enum MedicationFrequency {
    ONCE_DAILY("Once Daily"),
    TWICE_DAILY("Twice Daily"),
    THREE_TIMES_DAILY("Three Times Daily"),
    FOUR_TIMES_DAILY("Four Times Daily"),
    CUSTOM("Custom Schedule"),
    SPECIFIC_DAYS("Specific Days of the Week");

    private final String label;

    MedicationFrequency(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
