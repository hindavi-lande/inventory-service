package com.example.inventory.exception;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class PaymentValidationException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    public PaymentValidationException(Map<String, String> fieldErrors) {
        super("Validation failed");
        this.fieldErrors = Collections.unmodifiableMap(new LinkedHashMap<>(fieldErrors));
    }

    public PaymentValidationException(String field, String message) {
        this(Map.of(field, message));
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }
}
