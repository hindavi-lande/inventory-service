package com.example.inventory.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record StockAdjustmentRequest(
        @NotNull @NonZero
        Integer delta,

        @NotBlank @Size(max = 500)
        String reason
) {
}
