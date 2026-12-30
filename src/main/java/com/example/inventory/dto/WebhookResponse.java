package com.example.inventory.dto;

import com.example.inventory.entity.PaymentStatus;

import java.util.UUID;

public record WebhookResponse(
        boolean received,
        boolean processed,
        String providerEventId,
        UUID paymentId,
        PaymentStatus status,
        String message
) {
}
