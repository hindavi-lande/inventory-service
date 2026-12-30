package com.example.inventory.dto;

public record PaymentCreationResult(
        PaymentResponse payment,
        boolean created
) {
}
