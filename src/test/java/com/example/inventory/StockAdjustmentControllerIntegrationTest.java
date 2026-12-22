package com.example.inventory;

import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.StockAdjustmentRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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

    @Autowired
    private StockAdjustmentRepository stockAdjustmentRepository;

    @Autowired
    private ProductRepository productRepository;

    private final List<UUID> createdProductIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (UUID id : createdProductIds) {
            stockAdjustmentRepository.deleteAll(
                    stockAdjustmentRepository.findByProductIdOrderByTimestampDescIdDesc(id));
            if (productRepository.existsById(id)) {
                productRepository.deleteById(id);
            }
        }
        createdProductIds.clear();
    }

    private String uniqueSku() {
        return "ADJ-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    private Map<String, Object> productPayload(String sku, String name, int quantity) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sku", sku);
        body.put("name", name);
        body.put("category", "Hardware");
        body.put("quantityInStock", quantity);
        body.put("unitPrice", 19.99);
        body.put("reorderLevel", 5);
        return body;
    }

    private Map<String, Object> adjustmentPayload(String type, Integer quantityDelta,
                                                  String reason, String performedBy) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type);
        body.put("quantityDelta", quantityDelta);
        if (reason != null) {
            body.put("reason", reason);
        }
        body.put("performedBy", performedBy);
        return body;
    }

    private UUID createProduct(int quantity) throws Exception {
        String sku = uniqueSku();
        MvcResult result = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(productPayload(sku, "Adjustment Product", quantity))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID id = UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText());
        createdProductIds.add(id);
        return id;
    }

    private int currentQuantity(UUID productId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/products/{id}", productId))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("quantityInStock").asInt();
    }

    private long adjustmentCount(UUID productId) {
        return stockAdjustmentRepository.findByProductIdOrderByTimestampDescIdDesc(productId).size();
    }

    private MvcResult postAdjustment(UUID productId, String type, Integer delta, String reason, String performedBy)
            throws Exception {
        return mockMvc.perform(post("/api/products/{id}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                adjustmentPayload(type, delta, reason, performedBy))))
                .andReturn();
    }

    @Test
    void eachAdjustmentTypeUpdatesQuantityAndRecordsLedger() throws Exception {
        UUID productId = createProduct(20);

        MvcResult receipt = postAdjustment(productId, "RECEIPT", 5, "Delivery", "alice");
        assertThat(receipt.getResponse().getStatus()).isEqualTo(201);
        JsonNode receiptJson = objectMapper.readTree(receipt.getResponse().getContentAsString());
        assertThat(receiptJson.get("id").asText()).isNotBlank();
        assertThat(receiptJson.get("type").asText()).isEqualTo("RECEIPT");
        assertThat(receiptJson.get("delta").asInt()).isEqualTo(5);
        assertThat(receiptJson.get("resultingQuantity").asInt()).isEqualTo(25);
        assertThat(receiptJson.get("reason").asText()).isEqualTo("Delivery");
        assertThat(receiptJson.get("performedBy").asText()).isEqualTo("alice");
        assertThat(receiptJson.get("timestamp").asText()).isNotBlank();
        assertThat(currentQuantity(productId)).isEqualTo(25);

        MvcResult sale = postAdjustment(productId, "SALE", -4, "Customer order", "bob");
        assertThat(sale.getResponse().getStatus()).isEqualTo(201);
        assertThat(objectMapper.readTree(sale.getResponse().getContentAsString()).get("resultingQuantity").asInt())
                .isEqualTo(21);
        assertThat(currentQuantity(productId)).isEqualTo(21);

        MvcResult damage = postAdjustment(productId, "DAMAGE", -2, "Dropped", "carol");
        assertThat(damage.getResponse().getStatus()).isEqualTo(201);
        assertThat(objectMapper.readTree(damage.getResponse().getContentAsString()).get("resultingQuantity").asInt())
                .isEqualTo(19);
        assertThat(currentQuantity(productId)).isEqualTo(19);

        MvcResult returned = postAdjustment(productId, "RETURN", 3, "Customer return", "dave");
        assertThat(returned.getResponse().getStatus()).isEqualTo(201);
        assertThat(objectMapper.readTree(returned.getResponse().getContentAsString()).get("resultingQuantity").asInt())
                .isEqualTo(22);
        assertThat(currentQuantity(productId)).isEqualTo(22);

        MvcResult correction = postAdjustment(productId, "CORRECTION", 1, "Cycle count", "erin");
        assertThat(correction.getResponse().getStatus()).isEqualTo(201);
        assertThat(objectMapper.readTree(correction.getResponse().getContentAsString()).get("resultingQuantity").asInt())
                .isEqualTo(23);
        assertThat(currentQuantity(productId)).isEqualTo(23);

        assertThat(adjustmentCount(productId)).isEqualTo(5);
    }

    @Test
    void insufficientStockReturnsConflictAndPersistsNothing() throws Exception {
        UUID productId = createProduct(5);

        MvcResult result = postAdjustment(productId, "SALE", -6, "Too many", "alice");
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        JsonNode error = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(error.get("status").asInt()).isEqualTo(409);
        assertThat(error.get("message").asText()).contains("Insufficient stock");

        assertThat(currentQuantity(productId)).isEqualTo(5);
        assertThat(adjustmentCount(productId)).isZero();
    }

    @Test
    void zeroDeltaAndUnknownTypeReturnFieldLevelErrors() throws Exception {
        UUID productId = createProduct(10);

        mockMvc.perform(post("/api/products/{id}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                adjustmentPayload("RECEIPT", 0, null, "alice"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.quantityDelta").exists());

        mockMvc.perform(post("/api/products/{id}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                adjustmentPayload("UNKNOWN_TYPE", 1, null, "alice"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.type").exists());

        mockMvc.perform(post("/api/products/{id}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                adjustmentPayload("RECEIPT", null, null, "alice"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.quantityDelta").exists());

        mockMvc.perform(post("/api/products/{id}/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                adjustmentPayload("RECEIPT", 1, null, " "))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.performedBy").exists());

        assertThat(currentQuantity(productId)).isEqualTo(10);
        assertThat(adjustmentCount(productId)).isZero();
    }

    @Test
    void unknownProductReturnsNotFoundForPostAndGet() throws Exception {
        UUID unknownId = UUID.randomUUID();

        mockMvc.perform(post("/api/products/{id}/adjustments", unknownId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                adjustmentPayload("RECEIPT", 1, null, "alice"))))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/products/{id}/adjustments", unknownId))
                .andExpect(status().isNotFound());
    }

    @Test
    void getReturnsNewestFirstAndSupportsTypeFilter() throws Exception {
        UUID productId = createProduct(50);

        MvcResult first = postAdjustment(productId, "RECEIPT", 10, "First", "alice");
        Thread.sleep(10);
        MvcResult second = postAdjustment(productId, "SALE", -5, "Second", "bob");
        Thread.sleep(10);
        MvcResult third = postAdjustment(productId, "RECEIPT", 2, "Third", "carol");

        String firstId = objectMapper.readTree(first.getResponse().getContentAsString()).get("id").asText();
        String secondId = objectMapper.readTree(second.getResponse().getContentAsString()).get("id").asText();
        String thirdId = objectMapper.readTree(third.getResponse().getContentAsString()).get("id").asText();

        MvcResult listResult = mockMvc.perform(get("/api/products/{id}/adjustments", productId))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode list = objectMapper.readTree(listResult.getResponse().getContentAsString());
        assertThat(list.size()).isEqualTo(3);
        assertThat(list.get(0).get("id").asText()).isEqualTo(thirdId);
        assertThat(list.get(1).get("id").asText()).isEqualTo(secondId);
        assertThat(list.get(2).get("id").asText()).isEqualTo(firstId);
        assertThat(list.get(0).get("resultingQuantity").asInt()).isEqualTo(57);
        assertThat(list.get(1).get("resultingQuantity").asInt()).isEqualTo(55);
        assertThat(list.get(2).get("resultingQuantity").asInt()).isEqualTo(60);

        MvcResult saleFilter = mockMvc.perform(get("/api/products/{id}/adjustments", productId)
                        .param("type", "SALE"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode sales = objectMapper.readTree(saleFilter.getResponse().getContentAsString());
        assertThat(sales.size()).isEqualTo(1);
        assertThat(sales.get(0).get("delta").asInt()).isEqualTo(-5);

        MvcResult receiptFilter = mockMvc.perform(get("/api/products/{id}/adjustments", productId)
                        .param("type", "RECEIPT"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode receipts = objectMapper.readTree(receiptFilter.getResponse().getContentAsString());
        assertThat(receipts.size()).isEqualTo(2);
        assertThat(receipts.get(0).get("id").asText()).isEqualTo(thirdId);
        assertThat(receipts.get(1).get("id").asText()).isEqualTo(firstId);

        mockMvc.perform(get("/api/products/{id}/adjustments", productId)
                        .param("type", "BOGUS"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void putQuantityChangeCreatesCorrectionAndUnchangedPutCreatesNone() throws Exception {
        String sku = uniqueSku();
        MvcResult createResult = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(productPayload(sku, "Put Product", 10))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID productId = UUID.fromString(
                objectMapper.readTree(createResult.getResponse().getContentAsString()).get("id").asText());
        createdProductIds.add(productId);

        mockMvc.perform(put("/api/products/{id}", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(productPayload(sku, "Put Product", 15))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(15));

        List<com.example.inventory.entity.StockAdjustment> afterChange =
                stockAdjustmentRepository.findByProductIdOrderByTimestampDescIdDesc(productId);
        assertThat(afterChange).hasSize(1);
        com.example.inventory.entity.StockAdjustment correction = afterChange.get(0);
        assertThat(correction.getType().name()).isEqualTo("CORRECTION");
        assertThat(correction.getQuantityDelta()).isEqualTo(5);
        assertThat(correction.getResultingQuantity()).isEqualTo(15);
        assertThat(correction.getPerformedBy()).isEqualTo("system");
        assertThat(correction.getReason()).isNotBlank();

        mockMvc.perform(put("/api/products/{id}", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(productPayload(sku, "Put Product Renamed", 15))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(15));

        assertThat(adjustmentCount(productId)).isEqualTo(1);

        mockMvc.perform(delete("/api/products/{id}", productId))
                .andExpect(status().isNoContent());
    }

    @Test
    void staleVersionPutReturnsConflictWithRetryMessageAndNoPartialPersistence() throws Exception {
        String sku = uniqueSku();
        MvcResult createResult = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(productPayload(sku, "Versioned Product", 10))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsString());
        UUID productId = UUID.fromString(created.get("id").asText());
        createdProductIds.add(productId);
        long version = created.get("version").asLong();

        Map<String, Object> currentUpdate = productPayload(sku, "Versioned Product", 20);
        currentUpdate.put("version", version);
        mockMvc.perform(put("/api/products/{id}", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(currentUpdate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityInStock").value(20));

        Map<String, Object> staleUpdate = productPayload(sku, "Versioned Product", 30);
        staleUpdate.put("version", version);
        mockMvc.perform(put("/api/products/{id}", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(staleUpdate)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Product was modified concurrently; please retry"));

        assertThat(currentQuantity(productId)).isEqualTo(20);
        assertThat(adjustmentCount(productId)).isEqualTo(1);
    }
}
