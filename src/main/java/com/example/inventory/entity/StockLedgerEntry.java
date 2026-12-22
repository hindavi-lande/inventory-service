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

/**
 * Minimal stock movement ledger (INV-002) used to audit stock receipts and transfers.
 */
@Entity
@Table(name = "stock_ledger_entries",
        indexes = {
                @Index(name = "idx_stock_ledger_product", columnList = "product_id"),
                @Index(name = "idx_stock_ledger_warehouse", columnList = "warehouse_id"),
                @Index(name = "idx_stock_ledger_transfer", columnList = "transfer_id")
        })
public class StockLedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(nullable = false)
    private int delta;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private MovementType movementType;

    @Column(name = "transfer_id")
    private UUID transferId;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected StockLedgerEntry() {
    }

    public StockLedgerEntry(UUID productId, UUID warehouseId, int delta, MovementType movementType, UUID transferId) {
        this.productId = productId;
        this.warehouseId = warehouseId;
        this.delta = delta;
        this.movementType = movementType;
        this.transferId = transferId;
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

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public int getDelta() {
        return delta;
    }

    public MovementType getMovementType() {
        return movementType;
    }

    public UUID getTransferId() {
        return transferId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
