package com.example.inventory.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record ReservationRequest(
        @NotNull
        UUID productId,

        @NotBlank @Size(max = 64)
        String warehouseId,

        @NotNull @Min(1)
        Integer quantity,

        @NotNull @Min(60) @Max(86400)
        Integer ttlSeconds,

        @Size(max = 255)
        String reference
) {
}
