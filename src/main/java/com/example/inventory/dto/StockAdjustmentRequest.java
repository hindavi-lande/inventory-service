package com.example.inventory.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record StockAdjustmentRequest(
        @NotBlank
        @Pattern(regexp = "^(RECEIPT|SALE|DAMAGE|RETURN|CORRECTION)$",
                message = "must be one of RECEIPT, SALE, DAMAGE, RETURN, CORRECTION")
        String type,

        @NotNull
        Integer quantityDelta,

        @Size(max = 255)
        String reason,

        @NotBlank @Size(max = 120)
        String performedBy
) {
}
