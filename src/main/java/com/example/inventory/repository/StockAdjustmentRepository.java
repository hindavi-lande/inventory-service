package com.example.inventory.repository;

import com.example.inventory.entity.StockAdjustment;
import com.example.inventory.entity.StockAdjustmentType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface StockAdjustmentRepository extends JpaRepository<StockAdjustment, UUID> {

    List<StockAdjustment> findByProductIdOrderByTimestampDescIdDesc(UUID productId);

    List<StockAdjustment> findByProductIdAndTypeOrderByTimestampDescIdDesc(UUID productId, StockAdjustmentType type);
}
