package com.example.inventory.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record TransferRequest(
        @NotNull UUID productId,
        @NotNull UUID fromWarehouseId,
        @NotNull UUID toWarehouseId,
        @NotNull @Positive Integer quantity
) {
}
