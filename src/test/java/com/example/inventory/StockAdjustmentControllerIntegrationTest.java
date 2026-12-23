package com.example.inventory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class StockAdjustmentControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String productBody(String sku, String name, int quantity) {
        return """
                {
                  "sku": "%s",
                  "name": "%s",
                  "category": "Hardware",
                  "quantityInStock": %d,
                  "unitPrice": 19.99,
                  "reorderLevel": 5
                }
                """.formatted(sku, name, quantity);
    }

    private String adjustmentBody(int delta, String reason) {
        return """
                {
                  "delta": %d,
                  "reason": "%s"
                }
                """.formatted(delta, reason);
    }

    private String createProduct(String sku, int quantity) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody(sku, "Product " + sku, quantity)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode created = objectMapper.readTree(result.getResponse().getContentAsString());
        return created.get("id").asText();
    }

    @Test
    void positiveAdjustmentUpdatesProductAndAppendsLedgerEntry() throws Exception {
        String productId = createProduct("SKU-3001", 10);

        mockMvc.perform(post("/api/products/{productId}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody(5, "Stock received")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.productId").value(productId))
                .andExpect(jsonPath("$.delta").value(5))
                .andExpect(jsonPath("$.previousQuantity").value(10))
                .andExpect(jsonPath("$.resultingQuantity").value(15))
                .andExpect(jsonPath("$.reason").value("Stock received"))
                .andExpect(jsonPath("$.createdAt").exists());

        mockMvc.perform(get("/api/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(15));

        mockMvc.perform(get("/api/products/{productId}/adjustments", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].delta").value(5))
                .andExpect(jsonPath("$[0].previousQuantity").value(10))
                .andExpect(jsonPath("$[0].resultingQuantity").value(15));
    }

    @Test
    void negativeAdjustmentUpdatesProductAndRecordsPreviousAndResultingQuantities() throws Exception {
        String productId = createProduct("SKU-3002", 10);

        mockMvc.perform(post("/api/products/{productId}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody(-4, "Damaged goods")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.delta").value(-4))
                .andExpect(jsonPath("$.previousQuantity").value(10))
                .andExpect(jsonPath("$.resultingQuantity").value(6))
                .andExpect(jsonPath("$.reason").value("Damaged goods"));

        mockMvc.perform(get("/api/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(6));
    }

    @Test
    void ledgerReturnsEntriesNewestFirst() throws Exception {
        String productId = createProduct("SKU-3003", 0);

        mockMvc.perform(post("/api/products/{productId}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody(5, "First")))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/products/{productId}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody(3, "Second")))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/products/{productId}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody(-2, "Third")))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/products/{productId}/adjustments", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].reason").value("Third"))
                .andExpect(jsonPath("$[0].delta").value(-2))
                .andExpect(jsonPath("$[1].reason").value("Second"))
                .andExpect(jsonPath("$[1].delta").value(3))
                .andExpect(jsonPath("$[2].reason").value("First"))
                .andExpect(jsonPath("$[2].delta").value(5));

        mockMvc.perform(get("/api/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(6));
    }

    @Test
    void invalidAdjustmentPayloadReturnsFieldErrors() throws Exception {
        String productId = createProduct("SKU-3004", 10);

        mockMvc.perform(post("/api/products/{productId}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody(0, "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.delta").exists())
                .andExpect(jsonPath("$.fieldErrors.reason").exists());

        mockMvc.perform(post("/api/products/{productId}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.delta").exists())
                .andExpect(jsonPath("$.fieldErrors.reason").exists());

        mockMvc.perform(get("/api/products/{productId}/adjustments", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void adjustmentResultingInNegativeStockIsRejectedWithoutStateChange() throws Exception {
        String productId = createProduct("SKU-3005", 3);

        mockMvc.perform(post("/api/products/{productId}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody(-5, "Too many")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        mockMvc.perform(get("/api/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(3));

        mockMvc.perform(get("/api/products/{productId}/adjustments", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void unknownProductReturnsNotFoundForAdjustmentsAndLedger() throws Exception {
        String unknownId = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";

        mockMvc.perform(post("/api/products/{productId}/adjustments", unknownId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody(1, "No product")))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/products/{productId}/adjustments", unknownId))
                .andExpect(status().isNotFound());
    }
}
