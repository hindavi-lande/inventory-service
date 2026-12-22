package com.example.inventory.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.util.UUID;

/**
 * Authoritative stock position for a product in a warehouse.
 * StockLevel rows are owned by the stock layer (INV-004); when that layer is
 * absent, rows can be seeded directly or provisioned from Product.quantityInStock.
 */
@Entity
@Table(name = "stock_levels", uniqueConstraints = @UniqueConstraint(
        name = "uk_stock_product_warehouse", columnNames = {"product_id", "warehouse_id"}))
public class StockLevel {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "warehouse_id", nullable = false, length = 64)
    private String warehouseId;

    @Column(nullable = false)
    private int quantityOnHand;

    @Column(nullable = false)
    private int quantityReserved;

    @Version
    private long version;

    protected StockLevel() {
    }

    public StockLevel(UUID productId, String warehouseId, int quantityOnHand, int quantityReserved) {
        this.productId = productId;
        this.warehouseId = warehouseId;
        this.quantityOnHand = quantityOnHand;
        this.quantityReserved = quantityReserved;
    }

    public UUID getId() {
        return id;
    }

    public UUID getProductId() {
        return productId;
    }

    public String getWarehouseId() {
        return warehouseId;
    }

    public int getQuantityOnHand() {
        return quantityOnHand;
    }

    public void setQuantityOnHand(int quantityOnHand) {
        this.quantityOnHand = quantityOnHand;
    }

    public int getQuantityReserved() {
        return quantityReserved;
    }

    public void setQuantityReserved(int quantityReserved) {
        this.quantityReserved = quantityReserved;
    }

    public long getVersion() {
        return version;
    }

    public int getAvailable() {
        return quantityOnHand - quantityReserved;
    }
}
