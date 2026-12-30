package com.example.inventory.gateway;

import com.example.inventory.entity.PaymentStatus;

public record PaymentGatewayResult(
        String providerReference,
        PaymentStatus status
) {
}
