package com.example.inventory.dto;

import com.example.inventory.entity.StockAdjustment;
import com.example.inventory.entity.StockAdjustmentType;

import java.time.Instant;
import java.util.UUID;

public record StockAdjustmentResponse(
        UUID id,
        StockAdjustmentType type,
        int delta,
        int resultingQuantity,
        String reason,
        String performedBy,
        Instant timestamp
) {
    public static StockAdjustmentResponse from(StockAdjustment adjustment) {
        return new StockAdjustmentResponse(
                adjustment.getId(),
                adjustment.getType(),
                adjustment.getQuantityDelta(),
                adjustment.getResultingQuantity(),
                adjustment.getReason(),
                adjustment.getPerformedBy(),
                adjustment.getTimestamp()
        );
    }
}
