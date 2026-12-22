package com.famcura.entity;

/**
 * Counting unit for medication stock management.
 */
public enum InventoryUnit {
    TABLETS("Tablets"),
    CAPSULES("Capsules"),
    BOTTLES("Bottles"),
    PACKS("Packs"),
    MILLILITRES("Millilitres"),
    UNITS("Units"),
    INHALATIONS("Inhalations"),
    DROPS("Drops"),
    SACHETS("Sachets"),
    OTHER("Other");

    private final String label;

    InventoryUnit(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
