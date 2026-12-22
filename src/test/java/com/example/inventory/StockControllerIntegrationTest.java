package com.example.inventory;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class StockControllerIntegrationTest extends IntegrationTestSupport {

    @Test
    void receiveStockUpdatesLevelsAndDerivedProductTotal() throws Exception {
        String sku = uniqueSku();
        String createBody = """
                {
                  "sku": "%s",
                  "name": "Drill",
                  "category": "Hardware",
                  "quantityInStock": 99,
                  "unitPrice": 49.99,
                  "reorderLevel": 5
                }
                """.formatted(sku);
        MvcResult createResult = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantityInStock").value(0))
                .andReturn();
        String productId = idOf(createResult);

        String warehouseA = createWarehouse(uniqueWarehouseCode(), true);
        String warehouseB = createWarehouse(uniqueWarehouseCode(), true);

        JsonNode firstReceive = receiveStock(warehouseA, productId, 10);
        assertThat(firstReceive.get("quantityOnHand").asInt()).isEqualTo(10);
        assertThat(firstReceive.get("quantityReserved").asInt()).isZero();
        assertThat(firstReceive.get("quantityAvailable").asInt()).isEqualTo(10);

        JsonNode secondReceive = receiveStock(warehouseA, productId, 5);
        assertThat(secondReceive.get("quantityOnHand").asInt()).isEqualTo(15);

        JsonNode thirdReceive = receiveStock(warehouseB, productId, 7);
        assertThat(thirdReceive.get("quantityOnHand").asInt()).isEqualTo(7);

        mockMvc.perform(get("/api/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(22));

        JsonNode productStock = productStock(productId);
        assertThat(productStock.get("totalOnHand").asInt()).isEqualTo(22);
        assertThat(productStock.get("totalReserved").asInt()).isZero();
        assertThat(productStock.get("totalAvailable").asInt()).isEqualTo(22);
        assertThat(productStock.get("warehouses")).hasSize(2);

        int warehouseBreakdownTotal = 0;
        for (JsonNode entry : productStock.get("warehouses")) {
            warehouseBreakdownTotal += entry.get("quantityOnHand").asInt();
            assertThat(entry.get("quantityAvailable").asInt())
                    .isEqualTo(entry.get("quantityOnHand").asInt() - entry.get("quantityReserved").asInt());
        }
        assertThat(warehouseBreakdownTotal).isEqualTo(22);

        // List products also exposes the derived total.
        JsonNode products = jsonOf(mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andReturn());
        boolean found = false;
        for (JsonNode product : products) {
            if (productId.equals(product.get("id").asText())) {
                found = true;
                assertThat(product.get("quantityInStock").asInt()).isEqualTo(22);
            }
        }
        assertThat(found).isTrue();

        long ledgerEntries = stockLedgerRepository.findByProductIdOrderByCreatedAtAsc(
                java.util.UUID.fromString(productId)).size();
        assertThat(ledgerEntries).isEqualTo(3);
    }

    @Test
    void warehouseStockListIsPaginated() throws Exception {
        String warehouseId = createWarehouse(uniqueWarehouseCode(), true);
        String productA = createProduct(uniqueSku());
        String productB = createProduct(uniqueSku());
        String productC = createProduct(uniqueSku());

        receiveStock(warehouseId, productA, 1);
        receiveStock(warehouseId, productB, 2);
        receiveStock(warehouseId, productC, 3);

        mockMvc.perform(get("/api/warehouses/{id}/stock", warehouseId)
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));

        mockMvc.perform(get("/api/warehouses/{id}/stock", warehouseId)
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));
    }

    @Test
    void legacyProductPutCannotChangeStock() throws Exception {
        String sku = uniqueSku();
        String productId = createProduct(sku);
        String warehouseId = createWarehouse(uniqueWarehouseCode(), true);
        receiveStock(warehouseId, productId, 10);

        String updateBody = """
                {
                  "sku": "%s",
                  "name": "Updated Name",
                  "category": "Hardware",
                  "quantityInStock": 999,
                  "unitPrice": 29.99,
                  "reorderLevel": 3
                }
                """.formatted(sku);
        mockMvc.perform(put("/api/products/{id}", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Name"))
                .andExpect(jsonPath("$.quantityInStock").value(10));

        mockMvc.perform(get("/api/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(10));
    }

    @Test
    void receiveStockOnInactiveWarehouseReturnsConflict() throws Exception {
        String productId = createProduct(uniqueSku());
        String warehouseId = createWarehouse(uniqueWarehouseCode(), false);

        performReceiveStock(warehouseId, productId, 5)
                .andExpect(status().isConflict());

        assertThat(stockLevelRepository.findByProductIdAndWarehouseId(
                java.util.UUID.fromString(productId), java.util.UUID.fromString(warehouseId))).isEmpty();
    }

    @Test
    void receiveStockOnUnknownWarehouseOrProductReturnsNotFound() throws Exception {
        String productId = createProduct(uniqueSku());
        String warehouseId = createWarehouse(uniqueWarehouseCode(), true);
        String unknown = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";

        performReceiveStock(unknown, productId, 5)
                .andExpect(status().isNotFound());
        performReceiveStock(warehouseId, unknown, 5)
                .andExpect(status().isNotFound());
    }

    @Test
    void receiveStockValidationRejectsNonPositiveQuantity() throws Exception {
        String productId = createProduct(uniqueSku());
        String warehouseId = createWarehouse(uniqueWarehouseCode(), true);

        performReceiveStock(warehouseId, productId, 0)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.quantity").exists());
        performReceiveStock(warehouseId, productId, -3)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.quantity").exists());
    }

    @Test
    void unknownProductOrWarehouseStockQueriesReturnNotFound() throws Exception {
        String unknown = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";
        mockMvc.perform(get("/api/products/{id}/stock", unknown))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/warehouses/{id}/stock", unknown))
                .andExpect(status().isNotFound());
    }

    @Test
    void deletingProductRemovesItsStockLevels() throws Exception {
        String productId = createProduct(uniqueSku());
        String warehouseId = createWarehouse(uniqueWarehouseCode(), true);
        receiveStock(warehouseId, productId, 5);

        mockMvc.perform(delete("/api/products/{id}", productId))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/products/{id}/stock", productId))
                .andExpect(status().isNotFound());
        assertThat(stockLevelRepository.findAllByProductId(java.util.UUID.fromString(productId))).isEmpty();
    }
}
