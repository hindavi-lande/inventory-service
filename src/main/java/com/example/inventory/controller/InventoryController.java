package com.example.inventory.controller;

import com.example.inventory.dto.LowStockProductResponse;
import com.example.inventory.dto.PageResponse;
import com.example.inventory.service.ProductQuery;
import com.example.inventory.service.ProductService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    private final ProductService productService;

    public InventoryController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping("/low-stock")
    public PageResponse<LowStockProductResponse> findLowStock(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        ProductQuery query = ProductQuery.forLowStock(q, category, page, size, sort);
        return productService.findLowStock(query);
    }
}
