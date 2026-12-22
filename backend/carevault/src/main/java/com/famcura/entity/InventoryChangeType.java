package com.famcura.entity;

/**
 * Type of inventory stock movement recorded in refill history.
 */
public enum InventoryChangeType {
    INITIAL,
    REFILL,
    ADJUSTMENT,
    CONSUMED,
    RETURN
}
