package com.famcura.entity;

public enum AppointmentType {
    CHECKUP("General Checkup"),
    CONSULTATION("Doctor Consultation"),
    FOLLOW_UP("Follow-Up Visit"),
    LAB_TEST("Lab / Blood Test"),
    VACCINATION("Vaccination"),
    IMAGING("Imaging / Scan"),
    DENTAL("Dental Care"),
    EYE_CARE("Eye Care"),
    THERAPY("Therapy / Physio"),
    EMERGENCY("Urgent Care"),
    OTHER("Other");

    private final String label;

    AppointmentType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
