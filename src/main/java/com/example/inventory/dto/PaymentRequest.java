package com.example.inventory.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record PaymentRequest(
        @NotBlank @Size(max = 128)
        String orderId,

        @NotNull
        @DecimalMin(value = "0.01", message = "must be greater than 0")
        @Digits(integer = 10, fraction = 2, message = "must have at most 2 decimal places")
        BigDecimal amount,

        @NotBlank
        @Size(min = 3, max = 3, message = "must be a 3-letter ISO currency code")
        @Pattern(regexp = "^[A-Za-z]{3}$", message = "must be a 3-letter ISO currency code")
        String currency,

        @Size(max = 255)
        String description
) {
}
