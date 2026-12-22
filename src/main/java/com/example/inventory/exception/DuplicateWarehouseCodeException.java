package com.example.inventory.exception;

public class DuplicateWarehouseCodeException extends RuntimeException {

    public DuplicateWarehouseCodeException(String code) {
        super("A warehouse with code '" + code + "' already exists");
    }
}
