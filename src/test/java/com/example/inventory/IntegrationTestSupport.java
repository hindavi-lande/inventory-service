package com.example.inventory;

import com.example.inventory.repository.StockLedgerRepository;
import com.example.inventory.repository.StockLevelRepository;
import com.example.inventory.repository.TransferRepository;
import com.example.inventory.repository.WarehouseRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Locale;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

abstract class IntegrationTestSupport {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected WarehouseRepository warehouseRepository;

    @Autowired
    protected StockLevelRepository stockLevelRepository;

    @Autowired
    protected StockLedgerRepository stockLedgerRepository;

    @Autowired
    protected TransferRepository transferRepository;

    protected String uniqueToken() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
    }

    protected String uniqueSku() {
        return "SKU-" + uniqueToken();
    }

    protected String uniqueWarehouseCode() {
        return "WH-" + uniqueToken();
    }

    protected String createProduct(String sku) throws Exception {
        String body = """
                {
                  "sku": "%s",
                  "name": "Product %s",
                  "category": "Hardware",
                  "unitPrice": 19.99,
                  "reorderLevel": 5
                }
                """.formatted(sku, sku);
        MvcResult result = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return idOf(result);
    }

    protected ResultActions performCreateWarehouse(String code, Boolean active) throws Exception {
        String activeLiteral = active == null ? "" : ", \"active\": " + active;
        String body = """
                {
                  "code": "%s",
                  "name": "Warehouse %s",
                  "address": "1 Main St"%s
                }
                """.formatted(code, code, activeLiteral);
        return mockMvc.perform(post("/api/warehouses")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    protected String createWarehouse(String code, Boolean active) throws Exception {
        MvcResult result = performCreateWarehouse(code, active)
                .andExpect(status().isCreated())
                .andReturn();
        return idOf(result);
    }

    protected ResultActions performReceiveStock(String warehouseId, String productId, int quantity) throws Exception {
        String body = """
                {
                  "productId": "%s",
                  "quantity": %d
                }
                """.formatted(productId, quantity);
        return mockMvc.perform(post("/api/warehouses/{warehouseId}/stock", warehouseId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    protected JsonNode receiveStock(String warehouseId, String productId, int quantity) throws Exception {
        MvcResult result = performReceiveStock(warehouseId, productId, quantity)
                .andExpect(status().isCreated())
                .andReturn();
        return jsonOf(result);
    }

    protected ResultActions performTransfer(String idempotencyKey, String productId,
                                            String fromWarehouseId, String toWarehouseId, int quantity) throws Exception {
        String body = """
                {
                  "productId": "%s",
                  "fromWarehouseId": "%s",
                  "toWarehouseId": "%s",
                  "quantity": %d
                }
                """.formatted(productId, fromWarehouseId, toWarehouseId, quantity);
        MockHttpServletRequestBuilder builder = post("/api/transfers")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        return mockMvc.perform(builder);
    }

    protected JsonNode transfer(String idempotencyKey, String productId,
                                String fromWarehouseId, String toWarehouseId, int quantity) throws Exception {
        MvcResult result = performTransfer(idempotencyKey, productId, fromWarehouseId, toWarehouseId, quantity)
                .andExpect(status().isCreated())
                .andReturn();
        return jsonOf(result);
    }

    protected JsonNode productStock(String productId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/products/{id}/stock", productId))
                .andExpect(status().isOk())
                .andReturn();
        return jsonOf(result);
    }

    protected JsonNode jsonOf(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    protected String idOf(MvcResult result) throws Exception {
        return jsonOf(result).get("id").asText();
    }
}
