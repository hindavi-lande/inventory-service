package com.example.inventory;

import com.example.inventory.dto.StockAdjustmentRequest;
import com.example.inventory.entity.Product;
import com.example.inventory.exception.ErrorResponse;
import com.example.inventory.exception.GlobalExceptionHandler;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.StockAdjustmentRepository;
import com.example.inventory.service.StockAdjustmentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class StockAdjustmentConcurrencyIntegrationTest {

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private StockAdjustmentRepository stockAdjustmentRepository;

    @Autowired
    private StockAdjustmentService stockAdjustmentService;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private GlobalExceptionHandler globalExceptionHandler;

    @Test
    void staleProductWriteFailsWithOptimisticLockingExceptionAndHandlerReturns409() {
        Product product = new Product(
                "SKU-CONC-" + UUID.randomUUID().toString().replace("-", "").toUpperCase(),
                "Concurrency Product",
                "Hardware",
                10,
                new BigDecimal("5.00"),
                2
        );
        Product saved = productRepository.saveAndFlush(product);
        UUID productId = saved.getId();

        // Load a detached copy with the original version.
        Product stale = productRepository.findById(productId).orElseThrow();
        long staleVersion = stale.getVersion();

        // A concurrent transaction commits an adjustment, bumping the version.
        stockAdjustmentService.create(productId, new StockAdjustmentRequest(
                "RECEIPT", 3, "concurrent receipt", "tester"));

        Product updated = productRepository.findById(productId).orElseThrow();
        assertThat(updated.getVersion()).isGreaterThan(staleVersion);
        assertThat(updated.getQuantityInStock()).isEqualTo(13);

        // Attempting to write from the stale instance must fail.
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            stale.setQuantityInStock(stale.getQuantityInStock() + 1);
            productRepository.saveAndFlush(stale);
        })).isInstanceOf(OptimisticLockingFailureException.class);

        // Only the concurrent adjustment is persisted; the stale write did not land.
        Product afterConflict = productRepository.findById(productId).orElseThrow();
        assertThat(afterConflict.getQuantityInStock()).isEqualTo(13);
        assertThat(stockAdjustmentRepository.findByProductIdOrderByCreatedAtDescIdDesc(productId))
                .hasSize(1);

        // The exception handler maps optimistic locking failures to 409 with a retry message.
        ObjectOptimisticLockingFailureException conflict =
                new ObjectOptimisticLockingFailureException(Product.class, productId);
        ResponseEntity<ErrorResponse> response = globalExceptionHandler.handleOptimisticLocking(conflict);
        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).contains("retry");
    }
}
