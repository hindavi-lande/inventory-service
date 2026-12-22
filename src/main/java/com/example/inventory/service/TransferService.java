package com.example.inventory.service;

import com.example.inventory.dto.TransferRequest;
import com.example.inventory.dto.TransferResponse;
import com.example.inventory.entity.Transfer;
import com.example.inventory.entity.TransferStatus;
import com.example.inventory.entity.Warehouse;
import com.example.inventory.exception.ConcurrencyConflictException;
import com.example.inventory.exception.IdempotencyConflictException;
import com.example.inventory.exception.InactiveWarehouseException;
import com.example.inventory.exception.InsufficientStockException;
import com.example.inventory.exception.InvalidTransferException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.TransferRepository;
import com.example.inventory.repository.WarehouseRepository;
import jakarta.persistence.OptimisticLockException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
public class TransferService {

    private static final Logger log = LoggerFactory.getLogger(TransferService.class);

    private static final int MAX_ATTEMPTS = 5;
    private static final int IN_PROGRESS_POLL_ATTEMPTS = 40;
    private static final long IN_PROGRESS_POLL_MILLIS = 50L;
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;

    private final TransferRepository transferRepository;
    private final TransferExecutor transferExecutor;
    private final WarehouseRepository warehouseRepository;
    private final ProductRepository productRepository;

    public TransferService(TransferRepository transferRepository,
                           TransferExecutor transferExecutor,
                           WarehouseRepository warehouseRepository,
                           ProductRepository productRepository) {
        this.transferRepository = transferRepository;
        this.transferExecutor = transferExecutor;
        this.warehouseRepository = warehouseRepository;
        this.productRepository = productRepository;
    }

    public TransferResponse transfer(String idempotencyKeyHeader, TransferRequest request) {
        String idempotencyKey = normalizeIdempotencyKey(idempotencyKeyHeader);
        String requestHash = hash(request);

        Optional<Transfer> existing = transferRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return handleExisting(existing.get(), requestHash);
        }

        if (request.fromWarehouseId().equals(request.toWarehouseId())) {
            throw new InvalidTransferException("fromWarehouseId and toWarehouseId must be different");
        }

        validateReferences(request);

        Transfer pending;
        try {
            pending = transferExecutor.createPending(request, idempotencyKey, requestHash);
        } catch (DataIntegrityViolationException ex) {
            // Another request created the transfer with this idempotency key concurrently.
            Transfer raced = transferRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
            if (raced == null) {
                throw ex;
            }
            return handleExisting(raced, requestHash);
        }

        return executeWithRetries(pending.getId());
    }

    private TransferResponse handleExisting(Transfer existing, String requestHash) {
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new IdempotencyConflictException("Idempotency-Key '" + existing.getIdempotencyKey()
                    + "' was already used with a different request payload");
        }
        if (existing.getStatus() == TransferStatus.PENDING) {
            Transfer resolved = pollForCompletion(existing.getIdempotencyKey());
            if (resolved == null || resolved.getStatus() == TransferStatus.PENDING) {
                throw new ConcurrencyConflictException("Transfer with Idempotency-Key '"
                        + existing.getIdempotencyKey() + "' is still in progress");
            }
            existing = resolved;
        }
        if (existing.getStatus() == TransferStatus.COMPLETED) {
            return TransferResponse.from(existing);
        }
        throw failedTransferException(existing);
    }

    private Transfer pollForCompletion(String idempotencyKey) {
        for (int i = 0; i < IN_PROGRESS_POLL_ATTEMPTS; i++) {
            sleepQuietly(IN_PROGRESS_POLL_MILLIS);
            Optional<Transfer> current = transferRepository.findByIdempotencyKey(idempotencyKey);
            if (current.isPresent() && current.get().getStatus() != TransferStatus.PENDING) {
                return current.get();
            }
        }
        return transferRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
    }

    private TransferResponse executeWithRetries(UUID transferId) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return transferExecutor.attempt(transferId);
            } catch (RuntimeException ex) {
                if (isRetryable(ex)) {
                    if (attempt < MAX_ATTEMPTS) {
                        sleepBackoff(attempt);
                        continue;
                    }
                    ConcurrencyConflictException conflict = new ConcurrencyConflictException(
                            "Could not complete transfer after " + MAX_ATTEMPTS
                                    + " attempts due to concurrent stock updates");
                    markFailedSafely(transferId, conflict);
                    throw conflict;
                }
                markFailedSafely(transferId, ex);
                throw ex;
            }
        }
        ConcurrencyConflictException conflict = new ConcurrencyConflictException(
                "Could not complete transfer due to concurrent stock updates");
        markFailedSafely(transferId, conflict);
        throw conflict;
    }

    private void validateReferences(TransferRequest request) {
        Warehouse fromWarehouse = warehouseRepository.findById(request.fromWarehouseId())
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse", request.fromWarehouseId()));
        Warehouse toWarehouse = warehouseRepository.findById(request.toWarehouseId())
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse", request.toWarehouseId()));
        if (!fromWarehouse.isActive()) {
            throw new InactiveWarehouseException("Warehouse is inactive: " + fromWarehouse.getCode());
        }
        if (!toWarehouse.isActive()) {
            throw new InactiveWarehouseException("Warehouse is inactive: " + toWarehouse.getCode());
        }
        if (!productRepository.existsById(request.productId())) {
            throw new ResourceNotFoundException("Product", request.productId());
        }
    }

    private void markFailedSafely(UUID transferId, RuntimeException failure) {
        FailureDetails details = classify(failure);
        try {
            transferExecutor.markFailed(transferId, details.code, details.message, details.available);
        } catch (RuntimeException ex) {
            log.warn("Could not record failure for transfer {}", transferId, ex);
        }
    }

    private FailureDetails classify(RuntimeException ex) {
        if (ex instanceof InsufficientStockException insufficient) {
            return new FailureDetails("INSUFFICIENT_STOCK", insufficient.getMessage(), insufficient.getAvailable());
        }
        if (ex instanceof InactiveWarehouseException inactive) {
            return new FailureDetails("INACTIVE_WAREHOUSE", inactive.getMessage(), null);
        }
        if (ex instanceof ResourceNotFoundException notFound) {
            return new FailureDetails("NOT_FOUND", notFound.getMessage(), null);
        }
        if (ex instanceof InvalidTransferException invalid) {
            return new FailureDetails("INVALID_TRANSFER", invalid.getMessage(), null);
        }
        return new FailureDetails("CONCURRENCY_CONFLICT", ex.getMessage(), null);
    }

    private RuntimeException failedTransferException(Transfer transfer) {
        String code = transfer.getFailureCode();
        Integer available = transfer.getAvailableQuantity();
        String message = transfer.getFailureMessage();
        if ("INSUFFICIENT_STOCK".equals(code)) {
            int availableValue = available == null ? 0 : available;
            String effectiveMessage = message != null ? message
                    : "Insufficient stock: available=" + availableValue + ", requested=" + transfer.getQuantity();
            return new InsufficientStockException(effectiveMessage, availableValue, transfer.getQuantity());
        }
        if ("INACTIVE_WAREHOUSE".equals(code)) {
            return new InactiveWarehouseException(message != null ? message : "Warehouse is inactive");
        }
        if ("NOT_FOUND".equals(code)) {
            return new ResourceNotFoundException(message != null ? message : "Referenced resource not found");
        }
        if ("INVALID_TRANSFER".equals(code)) {
            return new InvalidTransferException(message != null ? message : "Invalid transfer request");
        }
        return new ConcurrencyConflictException(message != null ? message : "Transfer previously failed");
    }

    private boolean isRetryable(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof ConcurrencyFailureException
                    || current instanceof OptimisticLockException
                    || current instanceof DataIntegrityViolationException) {
                return true;
            }
            String className = current.getClass().getName();
            if (className.contains("OptimisticLock")
                    || className.contains("StaleState")
                    || className.contains("StaleObjectState")
                    || className.contains("LockAcquisition")
                    || className.contains("CannotAcquireLock")) {
                return true;
            }
            Throwable cause = current.getCause();
            if (cause == current) {
                break;
            }
            current = cause;
        }
        return false;
    }

    private String normalizeIdempotencyKey(String header) {
        if (header == null || header.isBlank()) {
            return UUID.randomUUID().toString();
        }
        String key = header.trim();
        if (key.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new InvalidTransferException("Idempotency-Key must be at most "
                    + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        return key;
    }

    private String hash(TransferRequest request) {
        String canonical = request.productId() + "|" + request.fromWarehouseId() + "|"
                + request.toWarehouseId() + "|" + request.quantity();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }

    private void sleepBackoff(int attempt) {
        long millis = 20L * attempt + (long) (Math.random() * 25);
        sleepQuietly(millis);
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ConcurrencyConflictException("Interrupted while waiting for concurrent stock update");
        }
    }

    private record FailureDetails(String code, String message, Integer available) {
    }
}
