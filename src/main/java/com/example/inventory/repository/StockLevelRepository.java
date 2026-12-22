package com.example.inventory.repository;

import com.example.inventory.entity.StockLevel;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StockLevelRepository extends JpaRepository<StockLevel, UUID> {

    Optional<StockLevel> findByProductIdAndWarehouseId(UUID productId, UUID warehouseId);

    Page<StockLevel> findAllByWarehouseId(UUID warehouseId, Pageable pageable);

    List<StockLevel> findAllByProductId(UUID productId);

    boolean existsByWarehouseId(UUID warehouseId);

    void deleteAllByProductId(UUID productId);

    @Query("select sum(s.quantityOnHand) from StockLevel s where s.productId = :productId")
    Long sumQuantityOnHandByProductId(@Param("productId") UUID productId);

    @Query("select s.productId as productId, sum(s.quantityOnHand) as total "
            + "from StockLevel s group by s.productId")
    List<ProductStockTotal> sumQuantityOnHandGroupedByProduct();

    interface ProductStockTotal {

        UUID getProductId();

        Long getTotal();
    }
}
