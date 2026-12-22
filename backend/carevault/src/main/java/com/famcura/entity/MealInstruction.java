package com.famcura.entity;

/**
 * Food-timing instruction for taking a medication.
 */
public enum MealInstruction {
    BEFORE_FOOD("Before Food"),
    AFTER_FOOD("After Food"),
    WITH_FOOD("With Food"),
    EMPTY_STOMACH("Empty Stomach"),
    NO_SPECIFIC("No Specific Instruction");

    private final String label;

    MealInstruction(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
