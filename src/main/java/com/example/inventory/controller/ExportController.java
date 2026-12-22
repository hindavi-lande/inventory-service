package com.example.inventory.controller;

import com.example.inventory.service.StockExportService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

@RestController
@RequestMapping("/api/exports")
public class ExportController {

    private final StockExportService stockExportService;

    public ExportController(StockExportService stockExportService) {
        this.stockExportService = stockExportService;
    }

    @GetMapping("/stock")
    public ResponseEntity<StreamingResponseBody> exportStock(
            @RequestParam(value = "format", defaultValue = "csv") String format,
            @RequestParam(value = "warehouseCode", required = false) String warehouseCode) {
        if (format == null || !"csv".equalsIgnoreCase(format.trim())) {
            throw new IllegalArgumentException(
                    "Unsupported export format '" + format + "'. Supported formats: csv");
        }
        String normalizedWarehouse = warehouseCode == null || warehouseCode.isBlank()
                ? null
                : warehouseCode.trim().toUpperCase(Locale.ROOT);
        StreamingResponseBody body = outputStream ->
                stockExportService.writeStockCsv(normalizedWarehouse, outputStream);

        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"stock-export.csv\"")
                .body(body);
    }
}
