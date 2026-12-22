package com.example.inventory;

import com.example.inventory.entity.MovementType;
import com.example.inventory.entity.StockLedgerEntry;
import com.example.inventory.entity.Transfer;
import com.example.inventory.entity.TransferStatus;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class TransferControllerIntegrationTest extends IntegrationTestSupport {

    @Test
    void transferMovesStockAtomicallyAndWritesLedgerForBothWarehouses() throws Exception {
        String productId = createProduct(uniqueSku());
        String warehouseA = createWarehouse(uniqueWarehouseCode(), true);
        String warehouseB = createWarehouse(uniqueWarehouseCode(), true);
        receiveStock(warehouseA, productId, 10);
        receiveStock(warehouseB, productId, 2);

        String key = "transfer-" + UUID.randomUUID();
        JsonNode response = transfer(key, productId, warehouseA, warehouseB, 4);
        assertThat(response.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(response.get("quantity").asInt()).isEqualTo(4);
        assertThat(response.get("idempotencyKey").asText()).isEqualTo(key);
        assertThat(response.get("completedAt").isNull()).isFalse();

        String transferId = response.get("id").asText();

        JsonNode breakdown = productStock(productId);
        assertThat(breakdown.get("totalOnHand").asInt()).isEqualTo(12);
        assertThat(breakdown.get("totalAvailable").asInt()).isEqualTo(12);
        int warehouseAOnHand = -1;
        int warehouseBOnHand = -1;
        for (JsonNode entry : breakdown.get("warehouses")) {
            if (warehouseA.equals(entry.get("warehouseId").asText())) {
                warehouseAOnHand = entry.get("quantityOnHand").asInt();
            } else if (warehouseB.equals(entry.get("warehouseId").asText())) {
                warehouseBOnHand = entry.get("quantityOnHand").asInt();
            }
        }
        assertThat(warehouseAOnHand).isEqualTo(6);
        assertThat(warehouseBOnHand).isEqualTo(6);

        mockMvc.perform(get("/api/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(12));

        List<StockLedgerEntry> ledgerEntries = stockLedgerRepository.findByTransferId(UUID.fromString(transferId));
        assertThat(ledgerEntries).hasSize(2);
        assertThat(ledgerEntries)
                .anySatisfy(entry -> {
                    assertThat(entry.getMovementType()).isEqualTo(MovementType.TRANSFER_OUT);
                    assertThat(entry.getWarehouseId()).isEqualTo(UUID.fromString(warehouseA));
                    assertThat(entry.getDelta()).isEqualTo(-4);
                    assertThat(entry.getProductId()).isEqualTo(UUID.fromString(productId));
                })
                .anySatisfy(entry -> {
                    assertThat(entry.getMovementType()).isEqualTo(MovementType.TRANSFER_IN);
                    assertThat(entry.getWarehouseId()).isEqualTo(UUID.fromString(warehouseB));
                    assertThat(entry.getDelta()).isEqualTo(4);
                    assertThat(entry.getProductId()).isEqualTo(UUID.fromString(productId));
                });

        Transfer saved = transferRepository.findById(UUID.fromString(transferId)).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getCompletedAt()).isNotNull();
        assertThat(saved.getFailedAt()).isNull();
    }

    @Test
    void insufficientStockReturnsConflictAndLeavesStockAndLedgerUnchanged() throws Exception {
        String productId = createProduct(uniqueSku());
        String warehouseA = createWarehouse(uniqueWarehouseCode(), true);
        String warehouseB = createWarehouse(uniqueWarehouseCode(), true);
        receiveStock(warehouseA, productId, 3);

        String key = "insufficient-" + UUID.randomUUID();
        performTransfer(key, productId, warehouseA, warehouseB, 5)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.available").value(3))
                .andExpect(jsonPath("$.requested").value(5));

        JsonNode breakdown = productStock(productId);
        assertThat(breakdown.get("totalOnHand").asInt()).isEqualTo(3);
        for (JsonNode entry : breakdown.get("warehouses")) {
            if (warehouseA.equals(entry.get("warehouseId").asText())) {
                assertThat(entry.get("quantityOnHand").asInt()).isEqualTo(3);
            }
        }
        assertThat(breakdown.get("warehouses")).hasSize(1);

        List<StockLedgerEntry> ledgerEntries = stockLedgerRepository.findByProductIdOrderByCreatedAtAsc(
                UUID.fromString(productId));
        assertThat(ledgerEntries).hasSize(1);
        assertThat(ledgerEntries.get(0).getMovementType()).isEqualTo(MovementType.RECEIVE);

        Transfer failed = transferRepository.findByIdempotencyKey(key).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(TransferStatus.FAILED);
        assertThat(failed.getFailedAt()).isNotNull();
        assertThat(failed.getCompletedAt()).isNull();
        assertThat(failed.getAvailableQuantity()).isEqualTo(3);

        // Replaying the same failed request returns the same conflict and does not create another transfer.
        performTransfer(key, productId, warehouseA, warehouseB, 5)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.available").value(3))
                .andExpect(jsonPath("$.requested").value(5));
        assertThat(transferRepository.findByProductIdOrderByCreatedAtAsc(UUID.fromString(productId))).hasSize(1);
        assertThat(stockLedgerRepository.findByProductIdOrderByCreatedAtAsc(UUID.fromString(productId))).hasSize(1);
    }

    @Test
    void transferWithoutSourceStockReturnsConflictWithZeroAvailable() throws Exception {
        String productId = createProduct(uniqueSku());
        String warehouseA = createWarehouse(uniqueWarehouseCode(), true);
        String warehouseB = createWarehouse(uniqueWarehouseCode(), true);

        performTransfer("empty-" + UUID.randomUUID(), productId, warehouseA, warehouseB, 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.available").value(0))
                .andExpect(jsonPath("$.requested").value(1));
    }

    @Test
    void idempotencyReplayReturnsOriginalResultAndConflictOnDifferentPayload() throws Exception {
        String productId = createProduct(uniqueSku());
        String warehouseA = createWarehouse(uniqueWarehouseCode(), true);
        String warehouseB = createWarehouse(uniqueWarehouseCode(), true);
        receiveStock(warehouseA, productId, 10);

        String key = "idem-" + UUID.randomUUID();
        JsonNode first = transfer(key, productId, warehouseA, warehouseB, 3);
        String firstId = first.get("id").asText();
        String firstCompletedAt = first.get("completedAt").asText();

        JsonNode replay = transfer(key, productId, warehouseA, warehouseB, 3);
        assertThat(replay.get("id").asText()).isEqualTo(firstId);
        assertThat(replay.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(replay.get("completedAt").asText()).isEqualTo(firstCompletedAt);

        JsonNode breakdown = productStock(productId);
        int warehouseAOnHand = 0;
        int warehouseBOnHand = 0;
        for (JsonNode entry : breakdown.get("warehouses")) {
            if (warehouseA.equals(entry.get("warehouseId").asText())) {
                warehouseAOnHand = entry.get("quantityOnHand").asInt();
            } else if (warehouseB.equals(entry.get("warehouseId").asText())) {
                warehouseBOnHand = entry.get("quantityOnHand").asInt();
            }
        }
        assertThat(warehouseAOnHand).isEqualTo(7);
        assertThat(warehouseBOnHand).isEqualTo(3);
        assertThat(stockLedgerRepository.findByTransferId(UUID.fromString(firstId))).hasSize(2);

        // Same key, different payload must be rejected and must not move stock.
        performTransfer(key, productId, warehouseA, warehouseB, 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        JsonNode afterConflict = productStock(productId);
        assertThat(afterConflict.get("totalOnHand").asInt()).isEqualTo(10);
        assertThat(transferRepository.findByProductIdOrderByCreatedAtAsc(UUID.fromString(productId))).hasSize(1);
    }

    @Test
    void transferValidationAndMissingResources() throws Exception {
        String productId = createProduct(uniqueSku());
        String warehouseA = createWarehouse(uniqueWarehouseCode(), true);
        String warehouseB = createWarehouse(uniqueWarehouseCode(), true);
        String inactiveWarehouse = createWarehouse(uniqueWarehouseCode(), false);
        String unknown = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";
        receiveStock(warehouseA, productId, 10);

        performTransfer("same-" + UUID.randomUUID(), productId, warehouseA, warehouseA, 1)
                .andExpect(status().isBadRequest());

        performTransfer("zero-" + UUID.randomUUID(), productId, warehouseA, warehouseB, 0)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.quantity").exists());

        performTransfer("unknown-product-" + UUID.randomUUID(), unknown, warehouseA, warehouseB, 1)
                .andExpect(status().isNotFound());

        performTransfer("unknown-from-" + UUID.randomUUID(), productId, unknown, warehouseB, 1)
                .andExpect(status().isNotFound());

        performTransfer("unknown-to-" + UUID.randomUUID(), productId, warehouseA, unknown, 1)
                .andExpect(status().isNotFound());

        performTransfer("inactive-from-" + UUID.randomUUID(), productId, inactiveWarehouse, warehouseB, 1)
                .andExpect(status().isConflict());

        performTransfer("inactive-to-" + UUID.randomUUID(), productId, warehouseA, inactiveWarehouse, 1)
                .andExpect(status().isConflict());

        // No stock or ledger movement happened for any rejected request.
        JsonNode breakdown = productStock(productId);
        assertThat(breakdown.get("totalOnHand").asInt()).isEqualTo(10);
        assertThat(breakdown.get("warehouses")).hasSize(1);
    }

    @Test
    void concurrentReplayWithSameIdempotencyKeyMovesStockOnlyOnce() throws Exception {
        String productId = createProduct(uniqueSku());
        String warehouseA = createWarehouse(uniqueWarehouseCode(), true);
        String warehouseB = createWarehouse(uniqueWarehouseCode(), true);
        receiveStock(warehouseA, productId, 10);
        receiveStock(warehouseB, productId, 1);

        String key = "concurrent-idem-" + UUID.randomUUID();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                var result = performTransfer(key, productId, warehouseA, warehouseB, 4).andReturn();
                JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
                return result.getResponse().getStatus() + ":" + body.path("id").asText();
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        List<String> responses = new ArrayList<>();
        for (Future<String> future : futures) {
            responses.add(future.get(30, TimeUnit.SECONDS));
        }
        executor.shutdownNow();

        assertThat(responses).allSatisfy(response -> assertThat(response).startsWith("201:"));
        String transferId = responses.get(0).split(":")[1];
        assertThat(responses.get(1).split(":")[1]).isEqualTo(transferId);

        JsonNode breakdown = productStock(productId);
        assertThat(breakdown.get("totalOnHand").asInt()).isEqualTo(11);
        int warehouseAOnHand = -1;
        int warehouseBOnHand = -1;
        for (JsonNode entry : breakdown.get("warehouses")) {
            if (warehouseA.equals(entry.get("warehouseId").asText())) {
                warehouseAOnHand = entry.get("quantityOnHand").asInt();
            } else if (warehouseB.equals(entry.get("warehouseId").asText())) {
                warehouseBOnHand = entry.get("quantityOnHand").asInt();
            }
        }
        assertThat(warehouseAOnHand).isEqualTo(6);
        assertThat(warehouseBOnHand).isEqualTo(5);
        assertThat(stockLedgerRepository.findByTransferId(UUID.fromString(transferId))).hasSize(2);
        assertThat(transferRepository.findByProductIdOrderByCreatedAtAsc(UUID.fromString(productId))).hasSize(1);
    }

    @Test
    void concurrentTransfersDoNotOversellOrLoseUpdates() throws Exception {
        String productId = createProduct(uniqueSku());
        String warehouseA = createWarehouse(uniqueWarehouseCode(), true);
        String warehouseB = createWarehouse(uniqueWarehouseCode(), true);
        receiveStock(warehouseA, productId, 5);
        receiveStock(warehouseB, productId, 1);

        int parallelRequests = 10;
        int transferQuantity = 1;
        ExecutorService executor = Executors.newFixedThreadPool(parallelRequests);
        CountDownLatch ready = new CountDownLatch(parallelRequests);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < parallelRequests; i++) {
            final String key = "concurrent-" + i + "-" + UUID.randomUUID();
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                ResultActions result = performTransfer(key, productId, warehouseA, warehouseB, transferQuantity);
                return result.andReturn().getResponse().getStatus();
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        int successes = 0;
        int conflicts = 0;
        for (Future<Integer> future : futures) {
            int status = future.get(30, TimeUnit.SECONDS);
            if (status == 201) {
                successes++;
            } else if (status == 409) {
                conflicts++;
            }
        }
        executor.shutdownNow();

        assertThat(successes).isEqualTo(5);
        assertThat(conflicts).isEqualTo(5);

        JsonNode breakdown = productStock(productId);
        assertThat(breakdown.get("totalOnHand").asInt()).isEqualTo(6);
        int warehouseAOnHand = -1;
        int warehouseBOnHand = -1;
        for (JsonNode entry : breakdown.get("warehouses")) {
            if (warehouseA.equals(entry.get("warehouseId").asText())) {
                warehouseAOnHand = entry.get("quantityOnHand").asInt();
            } else if (warehouseB.equals(entry.get("warehouseId").asText())) {
                warehouseBOnHand = entry.get("quantityOnHand").asInt();
            }
        }
        assertThat(warehouseAOnHand).isEqualTo(0);
        assertThat(warehouseBOnHand).isEqualTo(6);

        long completed = transferRepository.findByProductIdOrderByCreatedAtAsc(UUID.fromString(productId))
                .stream()
                .filter(t -> t.getStatus() == TransferStatus.COMPLETED)
                .count();
        assertThat(completed).isEqualTo(5);

        long ledgerTransferEntries = stockLedgerRepository.findByProductIdOrderByCreatedAtAsc(UUID.fromString(productId))
                .stream()
                .filter(entry -> entry.getMovementType() != MovementType.RECEIVE)
                .count();
        assertThat(ledgerTransferEntries).isEqualTo(10);
    }
}
