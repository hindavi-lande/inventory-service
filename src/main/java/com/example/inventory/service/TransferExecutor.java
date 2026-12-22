package com.example.inventory.service;

import com.example.inventory.dto.TransferRequest;
import com.example.inventory.dto.TransferResponse;
import com.example.inventory.entity.MovementType;
import com.example.inventory.entity.StockLedgerEntry;
import com.example.inventory.entity.StockLevel;
import com.example.inventory.entity.Transfer;
import com.example.inventory.entity.TransferStatus;
import com.example.inventory.entity.Warehouse;
import com.example.inventory.exception.ConcurrencyConflictException;
import com.example.inventory.exception.InactiveWarehouseException;
import com.example.inventory.exception.InsufficientStockException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.StockLedgerRepository;
import com.example.inventory.repository.StockLevelRepository;
import com.example.inventory.repository.TransferRepository;
import com.example.inventory.repository.WarehouseRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Runs each transfer attempt in its own fresh transaction so optimistic locking conflicts
 * roll back cleanly and can be retried by {@link TransferService}.
 */
@Component
public class TransferExecutor {

    private static final int MAX_MESSAGE_LENGTH = 500;

    private final TransferRepository transferRepository;
    private final WarehouseRepository warehouseRepository;
    private final ProductRepository productRepository;
    private final StockLevelRepository stockLevelRepository;
    private final StockLedgerRepository stockLedgerRepository;

    public TransferExecutor(TransferRepository transferRepository,
                            WarehouseRepository warehouseRepository,
                            ProductRepository productRepository,
                            StockLevelRepository stockLevelRepository,
                            StockLedgerRepository stockLedgerRepository) {
        this.transferRepository = transferRepository;
        this.warehouseRepository = warehouseRepository;
        this.productRepository = productRepository;
        this.stockLevelRepository = stockLevelRepository;
        this.stockLedgerRepository = stockLedgerRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Transfer createPending(TransferRequest request, String idempotencyKey, String requestHash) {
        Transfer transfer = new Transfer(
                request.productId(),
                request.fromWarehouseId(),
                request.toWarehouseId(),
                request.quantity(),
                idempotencyKey,
                requestHash
        );
        return transferRepository.saveAndFlush(transfer);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public TransferResponse attempt(UUID transferId) {
        Transfer transfer = transferRepository.findById(transferId)
                .orElseThrow(() -> new IllegalStateException("Transfer not found: " + transferId));
        if (transfer.getStatus() == TransferStatus.COMPLETED) {
            return TransferResponse.from(transfer);
        }
        if (transfer.getStatus() == TransferStatus.FAILED) {
            throw new ConcurrencyConflictException(transfer.getFailureMessage() != null
                    ? transfer.getFailureMessage()
                    : "Transfer has already failed");
        }

        UUID productId = transfer.getProductId();
        UUID fromWarehouseId = transfer.getFromWarehouseId();
        UUID toWarehouseId = transfer.getToWarehouseId();

        Warehouse fromWarehouse = warehouseRepository.findById(fromWarehouseId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse", fromWarehouseId));
        Warehouse toWarehouse = warehouseRepository.findById(toWarehouseId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse", toWarehouseId));
        if (!fromWarehouse.isActive()) {
            throw new InactiveWarehouseException("Warehouse is inactive: " + fromWarehouse.getCode());
        }
        if (!toWarehouse.isActive()) {
            throw new InactiveWarehouseException("Warehouse is inactive: " + toWarehouse.getCode());
        }
        productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product", productId));

        // Touch stock levels in a deterministic order to avoid deadlocks between opposite transfers.
        List<UUID> orderedWarehouseIds = new ArrayList<>(List.of(fromWarehouseId, toWarehouseId));
        orderedWarehouseIds.sort(Comparator.comparing(UUID::toString));

        Map<UUID, StockLevel> levels = new HashMap<>();
        for (UUID warehouseId : orderedWarehouseIds) {
            levels.put(warehouseId, stockLevelRepository
                    .findByProductIdAndWarehouseId(productId, warehouseId)
                    .orElse(null));
        }

        StockLevel fromLevel = levels.get(fromWarehouseId);
        StockLevel toLevel = levels.get(toWarehouseId);

        int available = fromLevel == null ? 0 : fromLevel.getQuantityAvailable();
        int quantity = transfer.getQuantity();
        if (fromLevel == null || available < quantity) {
            throw new InsufficientStockException(
                    "Insufficient stock in warehouse " + fromWarehouse.getCode()
                            + ": available=" + available + ", requested=" + quantity,
                    available,
                    quantity
            );
        }

        fromLevel.setQuantityOnHand(fromLevel.getQuantityOnHand() - quantity);
        if (toLevel == null) {
            toLevel = new StockLevel(productId, toWarehouseId);
            levels.put(toWarehouseId, toLevel);
        }
        toLevel.setQuantityOnHand(toLevel.getQuantityOnHand() + quantity);

        for (UUID warehouseId : orderedWarehouseIds) {
            StockLevel level = levels.get(warehouseId);
            if (level != null) {
                stockLevelRepository.saveAndFlush(level);
            }
        }

        stockLedgerRepository.save(new StockLedgerEntry(
                productId, fromWarehouseId, -quantity, MovementType.TRANSFER_OUT, transfer.getId()));
        stockLedgerRepository.save(new StockLedgerEntry(
                productId, toWarehouseId, quantity, MovementType.TRANSFER_IN, transfer.getId()));

        transfer.markCompleted(Instant.now().truncatedTo(ChronoUnit.MICROS));
        transferRepository.saveAndFlush(transfer);
        return TransferResponse.from(transfer);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID transferId, String failureCode, String failureMessage, Integer availableQuantity) {
        transferRepository.findById(transferId).ifPresent(transfer -> {
            if (transfer.getStatus() == TransferStatus.PENDING) {
                String message = failureMessage;
                if (message != null && message.length() > MAX_MESSAGE_LENGTH) {
                    message = message.substring(0, MAX_MESSAGE_LENGTH);
                }
                transfer.markFailed(failureCode, message, availableQuantity,
                        Instant.now().truncatedTo(ChronoUnit.MICROS));
                transferRepository.saveAndFlush(transfer);
            }
        });
    }
}
