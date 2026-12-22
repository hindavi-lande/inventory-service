package com.example.inventory.exception;

public class InactiveWarehouseException extends RuntimeException {

    public InactiveWarehouseException(String message) {
        super(message);
    }
}
