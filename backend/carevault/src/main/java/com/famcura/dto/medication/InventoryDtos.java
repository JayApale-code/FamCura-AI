package com.famcura.dto.medication;

import com.famcura.entity.InventoryChangeType;
import com.famcura.entity.InventoryUnit;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public final class InventoryDtos {
    private InventoryDtos() {}

    public record UpdateInventoryRequest(
            @NotNull(message = "Change type is required")
            InventoryChangeType changeType,
            @NotNull(message = "Quantity is required")
            BigDecimal quantity,
            InventoryUnit unit,
            @DecimalMin(value = "0.00", message = "Low stock threshold cannot be negative")
            BigDecimal lowStockThreshold,
            LocalDate purchaseDate,
            LocalDate expiryDate,
            Boolean stockTrackingEnabled,
            @Size(max = 500)
            String notes
    ) {}

    public record RefillHistoryResponse(
            Long id,
            Long medicationId,
            String medicationName,
            InventoryChangeType changeType,
            BigDecimal quantityDelta,
            BigDecimal quantityAfter,
            LocalDate purchaseDate,
            LocalDate expiryDate,
            String notes,
            Instant occurredAt
    ) {}
}
