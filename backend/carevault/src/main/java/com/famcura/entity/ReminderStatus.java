package com.famcura.entity;

/**
 * Persistent reminder delivery and acknowledgment status.
 */
public enum ReminderStatus {
    PENDING,
    DELIVERED,
    ACKNOWLEDGED,
    SNOOZED,
    DISMISSED,
    DISABLED
}
