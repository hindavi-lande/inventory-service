package com.example.inventory.dto;

import com.example.inventory.entity.Reservation;
import com.example.inventory.entity.ReservationStatus;

import java.time.Instant;
import java.util.UUID;

public record ReservationResponse(
        UUID id,
        UUID productId,
        String warehouseId,
        int quantity,
        ReservationStatus status,
        String reference,
        int ttlSeconds,
        Instant expiresAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static ReservationResponse from(Reservation reservation) {
        return new ReservationResponse(
                reservation.getId(),
                reservation.getProductId(),
                reservation.getWarehouseId(),
                reservation.getQuantity(),
                reservation.getStatus(),
                reservation.getReference(),
                reservation.getTtlSeconds(),
                reservation.getExpiresAt(),
                reservation.getCreatedAt(),
                reservation.getUpdatedAt()
        );
    }
}
