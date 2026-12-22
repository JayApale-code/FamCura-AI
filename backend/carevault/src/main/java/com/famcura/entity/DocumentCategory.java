package com.famcura.entity;

/**
 * Medical document categories supported inside the FamCura AI Medical Vault.
 */
public enum DocumentCategory {
    PRESCRIPTION("Prescriptions", "PRESCRIPTION"),
    BLOOD_TEST_REPORT("Blood Test Reports", "LAB"),
    LABORATORY_REPORT("Laboratory Reports", "LAB"),
    RADIOLOGY_IMAGING_REPORT("Radiology and Imaging Reports", "IMAGING"),
    X_RAY_REPORT("X-Ray Reports", "IMAGING"),
    MRI_REPORT("MRI Reports", "IMAGING"),
    CT_SCAN_REPORT("CT Scan Reports", "IMAGING"),
    HOSPITAL_DISCHARGE_SUMMARY("Hospital Discharge Summaries", "HOSPITAL"),
    DOCTOR_CONSULTATION_RECORD("Doctor Consultation Records", "HOSPITAL"),
    VACCINATION_RECORD("Vaccination Records", "OTHER"),
    MEDICAL_INSURANCE_DOCUMENT("Medical Insurance Documents", "OTHER"),
    SURGERY_OPERATION_RECORD("Surgery and Operation Records", "HOSPITAL"),
    ALLERGY_MEDICAL_HISTORY("Allergy and Medical History Documents", "OTHER"),
    OTHER("Other Medical Documents", "OTHER");

    private final String label;
    private final String group;

    DocumentCategory(String label, String group) {
        this.label = label;
        this.group = group;
    }

    public String getLabel() {
        return label;
    }

    public String getGroup() {
        return group;
    }
}
