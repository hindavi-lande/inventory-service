package com.example.inventory.exception;

import java.util.UUID;

public class WarehouseHasStockException extends RuntimeException {

    public WarehouseHasStockException(UUID id) {
        super("Warehouse cannot be deleted while it still has stock levels: " + id);
    }
}
