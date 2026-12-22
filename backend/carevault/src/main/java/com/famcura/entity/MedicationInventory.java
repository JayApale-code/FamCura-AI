package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Tracks physical stock level, unit, purchase date, low-stock threshold, and
 * expiry date for a single {@link Medication}.
 */
@Entity
@Table(
        name = "medication_inventory",
        indexes = {
                @Index(name = "idx_med_inv_med_id", columnList = "medication_id", unique = true),
                @Index(name = "idx_med_inv_expiry", columnList = "expiry_date")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MedicationInventory extends BaseEntity {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "medication_id", nullable = false, unique = true)
    private Medication medication;

    @Column(name = "initial_quantity", precision = 10, scale = 2)
    private BigDecimal initialQuantity;

    @Column(name = "current_quantity", precision = 10, scale = 2)
    private BigDecimal currentQuantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "unit", length = 24)
    @Builder.Default
    private InventoryUnit unit = InventoryUnit.TABLETS;

    @Column(name = "low_stock_threshold", precision = 10, scale = 2)
    private BigDecimal lowStockThreshold;

    @Column(name = "purchase_date")
    private LocalDate purchaseDate;

    @Column(name = "expiry_date")
    private LocalDate expiryDate;

    @Column(name = "stock_tracking_enabled", nullable = false)
    @Builder.Default
    private boolean stockTrackingEnabled = false;
}
