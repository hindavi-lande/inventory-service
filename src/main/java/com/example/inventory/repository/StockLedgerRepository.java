package com.example.inventory.repository;

import com.example.inventory.entity.StockLedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface StockLedgerRepository extends JpaRepository<StockLedgerEntry, UUID> {

    List<StockLedgerEntry> findByTransferId(UUID transferId);

    List<StockLedgerEntry> findByProductIdOrderByCreatedAtAsc(UUID productId);

    List<StockLedgerEntry> findByWarehouseIdOrderByCreatedAtAsc(UUID warehouseId);

    long countByTransferId(UUID transferId);
}
