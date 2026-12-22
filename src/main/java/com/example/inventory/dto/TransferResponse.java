package com.example.inventory.dto;

import com.example.inventory.entity.Transfer;
import com.example.inventory.entity.TransferStatus;

import java.time.Instant;
import java.util.UUID;

public record TransferResponse(
        UUID id,
        UUID productId,
        UUID fromWarehouseId,
        UUID toWarehouseId,
        int quantity,
        TransferStatus status,
        String idempotencyKey,
        Instant createdAt,
        Instant completedAt,
        Instant failedAt
) {
    public static TransferResponse from(Transfer transfer) {
        return new TransferResponse(
                transfer.getId(),
                transfer.getProductId(),
                transfer.getFromWarehouseId(),
                transfer.getToWarehouseId(),
                transfer.getQuantity(),
                transfer.getStatus(),
                transfer.getIdempotencyKey(),
                transfer.getCreatedAt(),
                transfer.getCompletedAt(),
                transfer.getFailedAt()
        );
    }
}
