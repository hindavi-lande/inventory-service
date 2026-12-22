package com.example.inventory.repository;

import com.example.inventory.entity.StockLedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface StockLedgerEntryRepository extends JpaRepository<StockLedgerEntry, UUID> {

    List<StockLedgerEntry> findByProductId(UUID productId);

    List<StockLedgerEntry> findByImportJobId(UUID importJobId);

    @Modifying
    @Query("delete from StockLedgerEntry e where e.product.id = :productId")
    void deleteByProductId(@Param("productId") UUID productId);
}
