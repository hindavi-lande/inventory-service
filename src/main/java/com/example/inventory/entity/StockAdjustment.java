package com.example.inventory.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "stock_adjustments", indexes = {
        @Index(name = "idx_stock_adjustments_product_id", columnList = "product_id")
})
public class StockAdjustment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private StockAdjustmentType type;

    @Column(nullable = false)
    private int quantityDelta;

    @Column(nullable = false)
    private int resultingQuantity;

    @Column(length = 500)
    private String reason;

    @Column(nullable = false, length = 100)
    private String performedBy;

    @Column(nullable = false)
    private Instant timestamp;

    protected StockAdjustment() {
    }

    public StockAdjustment(UUID productId, StockAdjustmentType type, int quantityDelta,
                           int resultingQuantity, String reason, String performedBy) {
        this.productId = productId;
        this.type = type;
        this.quantityDelta = quantityDelta;
        this.resultingQuantity = resultingQuantity;
        this.reason = reason;
        this.performedBy = performedBy;
    }

    @PrePersist
    void onCreate() {
        if (this.timestamp == null) {
            this.timestamp = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getProductId() {
        return productId;
    }

    public StockAdjustmentType getType() {
        return type;
    }

    public int getQuantityDelta() {
        return quantityDelta;
    }

    public int getResultingQuantity() {
        return resultingQuantity;
    }

    public String getReason() {
        return reason;
    }

    public String getPerformedBy() {
        return performedBy;
    }

    public Instant getTimestamp() {
        return timestamp;
    }
}
