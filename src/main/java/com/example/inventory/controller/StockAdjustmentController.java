package com.example.inventory.controller;

import com.example.inventory.dto.StockAdjustmentRequest;
import com.example.inventory.dto.StockAdjustmentResponse;
import com.example.inventory.entity.StockAdjustmentType;
import com.example.inventory.service.StockAdjustmentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/products/{id}/adjustments")
public class StockAdjustmentController {

    private final StockAdjustmentService stockAdjustmentService;

    public StockAdjustmentController(StockAdjustmentService stockAdjustmentService) {
        this.stockAdjustmentService = stockAdjustmentService;
    }

    @PostMapping
    public ResponseEntity<StockAdjustmentResponse> create(@PathVariable UUID id,
                                                          @Valid @RequestBody StockAdjustmentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(stockAdjustmentService.adjust(id, request));
    }

    @GetMapping
    public List<StockAdjustmentResponse> list(@PathVariable UUID id,
                                              @RequestParam(required = false) StockAdjustmentType type) {
        return stockAdjustmentService.list(id, type);
    }
}
