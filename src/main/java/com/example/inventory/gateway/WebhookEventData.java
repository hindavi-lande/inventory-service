package com.example.inventory.gateway;

import com.example.inventory.entity.PaymentStatus;

public record WebhookEventData(
        String providerEventId,
        String eventType,
        String providerReference,
        PaymentStatus status,
        String note
) {
}
