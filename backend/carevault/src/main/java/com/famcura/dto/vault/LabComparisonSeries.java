package com.famcura.dto.vault;

import java.time.LocalDate;
import java.util.List;

/**
 * Chronological comparison series for extracted lab measurements
 * that share the exact same normalized test name AND unit.
 */
public record LabComparisonSeries(
        String testName,
        String unit,
        String referenceRange,
        List<MeasurementPoint> measurements
) {
    public record MeasurementPoint(
            Long documentId,
            String documentTitle,
            String familyMemberName,
            LocalDate date,
            double numericValue,
            String rawValue,
            String flag,
            boolean verified
    ) {
    }
}
