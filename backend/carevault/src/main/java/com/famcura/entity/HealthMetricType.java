package com.famcura.entity;

/**
 * Supported health measurement types tracked inside FamCura AI.
 */
public enum HealthMetricType {
    BLOOD_PRESSURE("Blood Pressure", "mmHg"),
    BLOOD_SUGAR_FASTING("Blood Sugar (Fasting)", "mg/dL"),
    BLOOD_SUGAR_POST_MEAL("Blood Sugar (Post-Meal)", "mg/dL"),
    HEART_RATE("Heart Rate", "bpm"),
    SPO2("Blood Oxygen (SpO2)", "%"),
    TEMPERATURE("Body Temperature", "°F"),
    WEIGHT("Weight", "kg"),
    HEIGHT("Height", "cm"),
    BMI("BMI", "kg/m²"),
    RESPIRATORY_RATE("Respiratory Rate", "breaths/min"),
    CHOLESTEROL_TOTAL("Total Cholesterol", "mg/dL"),
    CUSTOM("Custom Measurement", "unit");

    private final String label;
    private final String defaultUnit;

    HealthMetricType(String label, String defaultUnit) {
        this.label = label;
        this.defaultUnit = defaultUnit;
    }

    public String getLabel() {
        return label;
    }

    public String getDefaultUnit() {
        return defaultUnit;
    }
}
