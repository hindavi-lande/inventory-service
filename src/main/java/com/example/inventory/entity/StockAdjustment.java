package com.example.inventory.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

    // Stored as a plain UUID column so ledger history survives product deletion.
    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(nullable = false)
    private int delta;

    @Column(nullable = false)
    private int previousQuantity;

    @Column(nullable = false)
    private int resultingQuantity;

    @Column(nullable = false, length = 500)
    private String reason;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected StockAdjustment() {
    }

    public StockAdjustment(UUID productId, int delta, int previousQuantity,
                           int resultingQuantity, String reason) {
        this.productId = productId;
        this.delta = delta;
        this.previousQuantity = previousQuantity;
        this.resultingQuantity = resultingQuantity;
        this.reason = reason;
    }

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getProductId() {
        return productId;
    }

    public int getDelta() {
        return delta;
    }

    public int getPreviousQuantity() {
        return previousQuantity;
    }

    public int getResultingQuantity() {
        return resultingQuantity;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
