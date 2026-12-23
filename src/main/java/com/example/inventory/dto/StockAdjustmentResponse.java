package com.example.inventory.dto;

import com.example.inventory.entity.StockAdjustment;

import java.time.Instant;
import java.util.UUID;

public record StockAdjustmentResponse(
        UUID id,
        UUID productId,
        int delta,
        int previousQuantity,
        int resultingQuantity,
        String reason,
        Instant createdAt
) {
    public static StockAdjustmentResponse from(StockAdjustment adjustment) {
        return new StockAdjustmentResponse(
                adjustment.getId(),
                adjustment.getProductId(),
                adjustment.getDelta(),
                adjustment.getPreviousQuantity(),
                adjustment.getResultingQuantity(),
                adjustment.getReason(),
                adjustment.getCreatedAt()
        );
    }
}
