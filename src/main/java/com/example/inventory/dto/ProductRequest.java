package com.example.inventory.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record ProductRequest(
        @NotBlank @Size(max = 64)
        @Pattern(regexp = "^[A-Z0-9-]+$", message = "must contain only uppercase letters, digits and hyphens")
        String sku,

        @NotBlank @Size(max = 200)
        String name,

        @Size(max = 100)
        String category,

        // Deprecated and ignored: stock is managed per warehouse via the stock endpoints.
        @Min(0)
        Integer quantityInStock,

        @NotNull @DecimalMin(value = "0.0", inclusive = true)
        BigDecimal unitPrice,

        @NotNull @Min(0)
        Integer reorderLevel
) {
}
