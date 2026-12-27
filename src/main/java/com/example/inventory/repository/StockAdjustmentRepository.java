package com.example.inventory.repository;

import com.example.inventory.entity.AdjustmentType;
import com.example.inventory.entity.StockAdjustment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface StockAdjustmentRepository extends JpaRepository<StockAdjustment, UUID> {

    List<StockAdjustment> findByProductIdOrderByCreatedAtDescIdDesc(UUID productId);

    List<StockAdjustment> findByProductIdAndTypeOrderByCreatedAtDescIdDesc(UUID productId, AdjustmentType type);

    void deleteByProductId(UUID productId);
}
