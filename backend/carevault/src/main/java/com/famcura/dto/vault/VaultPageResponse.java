package com.famcura.dto.vault;

import java.util.List;

/**
 * Paginated list response for Medical Vault search and filtering.
 */
public record VaultPageResponse<T>(
        List<T> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
