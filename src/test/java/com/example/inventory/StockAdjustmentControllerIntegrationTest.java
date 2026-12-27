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

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class StockAdjustmentControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String productBody(String sku, int quantity) {
        return """
                {
                  "sku": "%s",
                  "name": "Adjustment Test Product",
                  "category": "Hardware",
                  "quantityInStock": %d,
                  "unitPrice": 19.99,
                  "reorderLevel": 5
                }
                """.formatted(sku, quantity);
    }

    private String uniqueSku(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
    }

    private String createProduct(String sku, int quantity) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody(sku, quantity)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.get("id").asText();
    }

    private String adjustmentBody(String type, int delta, String reason, String performedBy) {
        return """
                {
                  "type": "%s",
                  "quantityDelta": %d,
                  "reason": "%s",
                  "performedBy": "%s"
                }
                """.formatted(type, delta, reason, performedBy);
    }

    @Test
    void eachAdjustmentTypeUpdatesStockAndReturnsCreatedBody() throws Exception {
        String id = createProduct(uniqueSku("SKU-ADJ"), 10);
        int expectedQuantity = 10;

        String[][] movements = {
                {"RECEIPT", "5"},
                {"SALE", "-3"},
                {"DAMAGE", "-2"},
                {"RETURN", "4"},
                {"CORRECTION", "-1"}
        };

        for (String[] movement : movements) {
            String type = movement[0];
            int delta = Integer.parseInt(movement[1]);
            expectedQuantity += delta;

            mockMvc.perform(post("/api/products/{id}/adjustments", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(adjustmentBody(type, delta, "test " + type, "tester")))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").exists())
                    .andExpect(jsonPath("$.type").value(type))
                    .andExpect(jsonPath("$.delta").value(delta))
                    .andExpect(jsonPath("$.resultingQuantity").value(expectedQuantity))
                    .andExpect(jsonPath("$.reason").value("test " + type))
                    .andExpect(jsonPath("$.performedBy").value("tester"))
                    .andExpect(jsonPath("$.timestamp").exists());

            mockMvc.perform(get("/api/products/{id}", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.quantityInStock").value(expectedQuantity));
        }

        mockMvc.perform(get("/api/products/{id}/adjustments", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(movements.length));
    }

    @Test
    void insufficientStockReturnsConflictAndLeavesStateUnchanged() throws Exception {
        String id = createProduct(uniqueSku("SKU-INS"), 5);

        mockMvc.perform(post("/api/products/{id}/adjustments", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody("SALE", -10, "oversell", "tester")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("available stock is 5")))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("requested delta is -10")));

        mockMvc.perform(get("/api/products/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(5));

        mockMvc.perform(get("/api/products/{id}/adjustments", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void zeroDeltaAndUnknownTypeReturnBadRequestWithFieldErrors() throws Exception {
        String id = createProduct(uniqueSku("SKU-BAD"), 10);

        mockMvc.perform(post("/api/products/{id}/adjustments", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody("RECEIPT", 0, "noop", "tester")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.quantityDelta").exists());

        mockMvc.perform(post("/api/products/{id}/adjustments", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody("UNKNOWN", 1, "bad type", "tester")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.type").exists());

        mockMvc.perform(get("/api/products/{id}/adjustments", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void unknownProductReturnsNotFoundOnPostAndGet() throws Exception {
        String unknownId = UUID.randomUUID().toString();

        mockMvc.perform(post("/api/products/{id}/adjustments", unknownId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody("RECEIPT", 1, "missing", "tester")))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/products/{id}/adjustments", unknownId))
                .andExpect(status().isNotFound());
    }

    @Test
    void listingIsNewestFirstAndSupportsTypeFilter() throws Exception {
        String id = createProduct(uniqueSku("SKU-LIST"), 20);

        mockMvc.perform(post("/api/products/{id}/adjustments", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody("RECEIPT", 5, "first", "tester")))
                .andExpect(status().isCreated());
        Thread.sleep(15);
        mockMvc.perform(post("/api/products/{id}/adjustments", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody("DAMAGE", -2, "second", "tester")))
                .andExpect(status().isCreated());
        Thread.sleep(15);
        mockMvc.perform(post("/api/products/{id}/adjustments", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustmentBody("DAMAGE", -1, "third", "tester")))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/products/{id}/adjustments", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].reason").value("third"))
                .andExpect(jsonPath("$[1].reason").value("second"))
                .andExpect(jsonPath("$[2].reason").value("first"));

        mockMvc.perform(get("/api/products/{id}/adjustments", id).param("type", "DAMAGE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].type").value("DAMAGE"))
                .andExpect(jsonPath("$[0].reason").value("third"))
                .andExpect(jsonPath("$[1].type").value("DAMAGE"))
                .andExpect(jsonPath("$[1].reason").value("second"));

        mockMvc.perform(get("/api/products/{id}/adjustments", id).param("type", "SALE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void unknownListTypeFilterReturnsBadRequest() throws Exception {
        String id = createProduct(uniqueSku("SKU-FILT"), 5);

        mockMvc.perform(get("/api/products/{id}/adjustments", id).param("type", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.type").exists());
    }

    @Test
    void putChangingQuantityRecordsCorrectionAndUnchangedRecordsNothing() throws Exception {
        String sku = uniqueSku("SKU-PUT");
        String id = createProduct(sku, 10);

        mockMvc.perform(put("/api/products/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody(sku, 25)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(25));

        mockMvc.perform(get("/api/products/{id}/adjustments", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("CORRECTION"))
                .andExpect(jsonPath("$[0].delta").value(15))
                .andExpect(jsonPath("$[0].resultingQuantity").value(25))
                .andExpect(jsonPath("$[0].performedBy").value("system"))
                .andExpect(jsonPath("$[0].reason").value(org.hamcrest.Matchers.containsString("System: quantity updated via PUT")));

        mockMvc.perform(put("/api/products/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody(sku, 25)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(25));

        mockMvc.perform(get("/api/products/{id}/adjustments", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }
}
