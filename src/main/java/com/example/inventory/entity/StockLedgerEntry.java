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
@Table(name = "stock_ledger_entries")
public class StockLedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LedgerEntryType type;

    @Column(nullable = false)
    private int quantityDelta;

    @Column(nullable = false)
    private int resultingQuantity;

    @Column(length = 255)
    private String reason;

    @Column(name = "import_job_id")
    private UUID importJobId;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected StockLedgerEntry() {
    }

    public StockLedgerEntry(Product product, Warehouse warehouse, LedgerEntryType type,
                            int quantityDelta, int resultingQuantity, String reason, UUID importJobId) {
        this.product = product;
        this.warehouse = warehouse;
        this.type = type;
        this.quantityDelta = quantityDelta;
        this.resultingQuantity = resultingQuantity;
        this.reason = reason;
        this.importJobId = importJobId;
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public Product getProduct() {
        return product;
    }

    public Warehouse getWarehouse() {
        return warehouse;
    }

    public LedgerEntryType getType() {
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

    public UUID getImportJobId() {
        return importJobId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
