package com.example.inventory.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "stock_adjustments")
public class StockAdjustment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private AdjustmentType type;

    @Column(nullable = false)
    private int quantityDelta;

    @Column(nullable = false)
    private int resultingQuantity;

    @Column(length = 255)
    private String reason;

    @Column(nullable = false, length = 120)
    private String performedBy;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected StockAdjustment() {
    }

    public StockAdjustment(Product product, AdjustmentType type, int quantityDelta,
                           int resultingQuantity, String reason, String performedBy) {
        this.product = product;
        this.type = type;
        this.quantityDelta = quantityDelta;
        this.resultingQuantity = resultingQuantity;
        this.reason = reason;
        this.performedBy = performedBy;
    }

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public Product getProduct() {
        return product;
    }

    public AdjustmentType getType() {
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

    public Instant getCreatedAt() {
        return createdAt;
    }
}
