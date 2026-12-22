package com.famcura.entity;

/**
 * Status of a single scheduled medication dose.
 * A dose is never marked TAKEN automatically.
 */
public enum DoseStatus {
    UPCOMING,
    DUE,
    SNOOZED,
    TAKEN,
    SKIPPED,
    MISSED
}
