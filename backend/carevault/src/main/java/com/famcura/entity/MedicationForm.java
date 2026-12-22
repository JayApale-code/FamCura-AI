package com.famcura.entity;

/**
 * Physical dosage form of a medication.
 */
public enum MedicationForm {
    TABLET("Tablet"),
    CAPSULE("Capsule"),
    SYRUP("Syrup"),
    INJECTION("Injection"),
    DROPS("Drops"),
    CREAM("Cream"),
    INHALER("Inhaler"),
    POWDER("Powder"),
    OTHER("Other");

    private final String label;

    MedicationForm(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
