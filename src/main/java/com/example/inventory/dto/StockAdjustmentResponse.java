package com.example.inventory.dto;

import com.example.inventory.entity.AdjustmentType;
import com.example.inventory.entity.StockAdjustment;

import java.time.Instant;
import java.util.UUID;

public record StockAdjustmentResponse(
        UUID id,
        UUID productId,
        AdjustmentType type,
        int delta,
        int resultingQuantity,
        String reason,
        String performedBy,
        Instant timestamp
) {
    public static StockAdjustmentResponse from(StockAdjustment adjustment) {
        return new StockAdjustmentResponse(
                adjustment.getId(),
                adjustment.getProduct().getId(),
                adjustment.getType(),
                adjustment.getQuantityDelta(),
                adjustment.getResultingQuantity(),
                adjustment.getReason(),
                adjustment.getPerformedBy(),
                adjustment.getCreatedAt()
        );
    }
}
