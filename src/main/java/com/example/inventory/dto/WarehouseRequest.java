package com.example.inventory.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record WarehouseRequest(
        @NotBlank @Size(max = 64)
        @Pattern(regexp = "^[A-Z0-9-]+$", message = "must contain only uppercase letters, digits and hyphens")
        String code,

        @NotBlank @Size(max = 200)
        String name,

        @Size(max = 500)
        String address,

        Boolean active
) {
}
