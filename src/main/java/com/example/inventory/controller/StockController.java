package com.example.inventory.controller;

import com.example.inventory.dto.ProductStockResponse;
import com.example.inventory.dto.StockLevelResponse;
import com.example.inventory.dto.StockReceiveRequest;
import com.example.inventory.service.StockService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class StockController {

    private final StockService stockService;

    public StockController(StockService stockService) {
        this.stockService = stockService;
    }

    @PostMapping("/api/warehouses/{warehouseId}/stock")
    public ResponseEntity<StockLevelResponse> receiveStock(@PathVariable UUID warehouseId,
                                                           @Valid @RequestBody StockReceiveRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(stockService.receiveStock(warehouseId, request));
    }

    @GetMapping("/api/warehouses/{warehouseId}/stock")
    public Page<StockLevelResponse> getWarehouseStock(@PathVariable UUID warehouseId,
                                                      @RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        return stockService.getWarehouseStock(warehouseId, page, size);
    }

    @GetMapping("/api/products/{productId}/stock")
    public ProductStockResponse getProductStock(@PathVariable UUID productId) {
        return stockService.getProductStock(productId);
    }
}
