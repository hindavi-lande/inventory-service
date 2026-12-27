package com.example.inventory.exception;

import java.util.Map;

public class InvalidAdjustmentException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    public InvalidAdjustmentException(String field, String message) {
        super("Validation failed");
        this.fieldErrors = Map.of(field, message);
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }
}
