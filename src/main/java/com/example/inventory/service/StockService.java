package com.example.inventory.service;

import com.example.inventory.dto.ProductStockResponse;
import com.example.inventory.dto.StockLevelResponse;
import com.example.inventory.dto.StockReceiveRequest;
import com.example.inventory.entity.MovementType;
import com.example.inventory.entity.Product;
import com.example.inventory.entity.StockLedgerEntry;
import com.example.inventory.entity.StockLevel;
import com.example.inventory.entity.Warehouse;
import com.example.inventory.exception.InactiveWarehouseException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.StockLedgerRepository;
import com.example.inventory.repository.StockLevelRepository;
import com.example.inventory.repository.WarehouseRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class StockService {

    private static final int MAX_PAGE_SIZE = 200;

    private final WarehouseRepository warehouseRepository;
    private final ProductRepository productRepository;
    private final StockLevelRepository stockLevelRepository;
    private final StockLedgerRepository stockLedgerRepository;

    public StockService(WarehouseRepository warehouseRepository,
                        ProductRepository productRepository,
                        StockLevelRepository stockLevelRepository,
                        StockLedgerRepository stockLedgerRepository) {
        this.warehouseRepository = warehouseRepository;
        this.productRepository = productRepository;
        this.stockLevelRepository = stockLevelRepository;
        this.stockLedgerRepository = stockLedgerRepository;
    }

    @Transactional
    public StockLevelResponse receiveStock(UUID warehouseId, StockReceiveRequest request) {
        Warehouse warehouse = warehouseRepository.findById(warehouseId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse", warehouseId));
        if (!warehouse.isActive()) {
            throw new InactiveWarehouseException("Warehouse is inactive: " + warehouse.getCode());
        }
        Product product = productRepository.findById(request.productId())
                .orElseThrow(() -> new ResourceNotFoundException("Product", request.productId()));

        StockLevel level = stockLevelRepository
                .findByProductIdAndWarehouseId(product.getId(), warehouseId)
                .orElseGet(() -> new StockLevel(product.getId(), warehouseId));
        level.setQuantityOnHand(level.getQuantityOnHand() + request.quantity());
        StockLevel saved = stockLevelRepository.saveAndFlush(level);
        stockLedgerRepository.save(new StockLedgerEntry(
                product.getId(), warehouseId, request.quantity(), MovementType.RECEIVE, null));
        return StockLevelResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public Page<StockLevelResponse> getWarehouseStock(UUID warehouseId, int page, int size) {
        if (!warehouseRepository.existsById(warehouseId)) {
            throw new ResourceNotFoundException("Warehouse", warehouseId);
        }
        if (page < 0) {
            throw new IllegalArgumentException("page must be >= 0");
        }
        if (size < 1) {
            throw new IllegalArgumentException("size must be >= 1");
        }
        int boundedSize = Math.min(size, MAX_PAGE_SIZE);
        Pageable pageable = PageRequest.of(page, boundedSize,
                Sort.by(Sort.Direction.ASC, "productId"));
        return stockLevelRepository.findAllByWarehouseId(warehouseId, pageable)
                .map(StockLevelResponse::from);
    }

    @Transactional(readOnly = true)
    public ProductStockResponse getProductStock(UUID productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product", productId));
        List<StockLevel> levels = stockLevelRepository.findAllByProductId(product.getId());

        Set<UUID> warehouseIds = levels.stream()
                .map(StockLevel::getWarehouseId)
                .collect(Collectors.toSet());
        Map<UUID, Warehouse> warehouses = warehouseRepository.findAllById(warehouseIds).stream()
                .collect(Collectors.toMap(Warehouse::getId, Function.identity()));

        List<ProductStockResponse.WarehouseStock> breakdown = levels.stream()
                .sorted(Comparator.comparing(level -> {
                    Warehouse warehouse = warehouses.get(level.getWarehouseId());
                    return warehouse != null ? warehouse.getCode() : "";
                }))
                .map(level -> {
                    Warehouse warehouse = warehouses.get(level.getWarehouseId());
                    return new ProductStockResponse.WarehouseStock(
                            level.getWarehouseId(),
                            warehouse != null ? warehouse.getCode() : null,
                            warehouse != null ? warehouse.getName() : null,
                            warehouse != null && warehouse.isActive(),
                            level.getQuantityOnHand(),
                            level.getQuantityReserved(),
                            level.getQuantityAvailable()
                    );
                })
                .toList();

        int totalOnHand = levels.stream().mapToInt(StockLevel::getQuantityOnHand).sum();
        int totalReserved = levels.stream().mapToInt(StockLevel::getQuantityReserved).sum();
        int totalAvailable = levels.stream().mapToInt(StockLevel::getQuantityAvailable).sum();

        return new ProductStockResponse(
                product.getId(),
                totalOnHand,
                totalReserved,
                totalAvailable,
                breakdown
        );
    }
}
