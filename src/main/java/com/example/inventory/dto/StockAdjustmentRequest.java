package com.example.inventory.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record StockAdjustmentRequest(
        String type,

        Integer quantityDelta,

        @Size(max = 500)
        String reason,

        @NotBlank @Size(max = 100)
        String performedBy
) {
}
