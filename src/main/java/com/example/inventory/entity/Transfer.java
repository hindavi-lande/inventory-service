package com.example.inventory.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "transfers",
        uniqueConstraints = @UniqueConstraint(name = "uk_transfer_idempotency_key",
                columnNames = "idempotency_key"))
public class Transfer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "from_warehouse_id", nullable = false)
    private UUID fromWarehouseId;

    @Column(name = "to_warehouse_id", nullable = false)
    private UUID toWarehouseId;

    @Column(nullable = false)
    private int quantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TransferStatus status = TransferStatus.PENDING;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "failure_code", length = 40)
    private String failureCode;

    @Column(name = "failure_message", length = 500)
    private String failureMessage;

    @Column(name = "available_quantity")
    private Integer availableQuantity;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant completedAt;

    private Instant failedAt;

    protected Transfer() {
    }

    public Transfer(UUID productId, UUID fromWarehouseId, UUID toWarehouseId, int quantity,
                    String idempotencyKey, String requestHash) {
        this.productId = productId;
        this.fromWarehouseId = fromWarehouseId;
        this.toWarehouseId = toWarehouseId;
        this.quantity = quantity;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.status = TransferStatus.PENDING;
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public void markCompleted(Instant when) {
        this.status = TransferStatus.COMPLETED;
        this.completedAt = when;
        this.failureCode = null;
        this.failureMessage = null;
        this.availableQuantity = null;
    }

    public void markFailed(String failureCode, String failureMessage, Integer availableQuantity, Instant when) {
        this.status = TransferStatus.FAILED;
        this.failedAt = when;
        this.failureCode = failureCode;
        this.failureMessage = failureMessage;
        this.availableQuantity = availableQuantity;
    }

    public UUID getId() {
        return id;
    }

    public UUID getProductId() {
        return productId;
    }

    public UUID getFromWarehouseId() {
        return fromWarehouseId;
    }

    public UUID getToWarehouseId() {
        return toWarehouseId;
    }

    public int getQuantity() {
        return quantity;
    }

    public TransferStatus getStatus() {
        return status;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public String getFailureMessage() {
        return failureMessage;
    }

    public Integer getAvailableQuantity() {
        return availableQuantity;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public Instant getFailedAt() {
        return failedAt;
    }
}
