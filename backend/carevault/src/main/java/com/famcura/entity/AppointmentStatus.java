package com.famcura.entity;

public enum AppointmentStatus {
    UPCOMING("Upcoming"),
    COMPLETED("Completed"),
    RESCHEDULED("Rescheduled"),
    CANCELLED("Cancelled"),
    MISSED("Missed");

    private final String label;

    AppointmentStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
