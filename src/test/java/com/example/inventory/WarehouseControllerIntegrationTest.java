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
class WarehouseControllerIntegrationTest extends IntegrationTestSupport {

    @Test
    void createListUpdateAndDeleteWarehouse() throws Exception {
        String code = uniqueWarehouseCode();

        MvcResult createResult = performCreateWarehouse(code, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.active").value(true))
                .andReturn();
        String id = idOf(createResult);

        mockMvc.perform(get("/api/warehouses/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Warehouse " + code));

        JsonNode list = jsonOf(mockMvc.perform(get("/api/warehouses"))
                .andExpect(status().isOk())
                .andReturn());
        boolean found = false;
        for (JsonNode warehouse : list) {
            if (code.equals(warehouse.get("code").asText())) {
                found = true;
                break;
            }
        }
        assertThat(found).isTrue();

        String updateBody = """
                {
                  "code": "%s",
                  "name": "Renamed Warehouse",
                  "address": "2 Second St",
                  "active": false
                }
                """.formatted(code);
        mockMvc.perform(put("/api/warehouses/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed Warehouse"))
                .andExpect(jsonPath("$.address").value("2 Second St"))
                .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(get("/api/warehouses/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(delete("/api/warehouses/{id}", id))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/warehouses/{id}", id))
                .andExpect(status().isNotFound());
    }

    @Test
    void duplicateWarehouseCodeReturnsConflict() throws Exception {
        String code = uniqueWarehouseCode();
        performCreateWarehouse(code, true).andExpect(status().isCreated());

        performCreateWarehouse(code, true)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void invalidWarehousePayloadReturnsBadRequestWithFieldErrors() throws Exception {
        String invalid = """
                {
                  "code": "lowercase code",
                  "name": "",
                  "address": "x"
                }
                """;
        mockMvc.perform(post("/api/warehouses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.code").exists())
                .andExpect(jsonPath("$.fieldErrors.name").exists());
    }

    @Test
    void unknownWarehouseReturnsNotFound() throws Exception {
        String unknown = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";
        mockMvc.perform(get("/api/warehouses/{id}", unknown))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/warehouses/{id}", unknown))
                .andExpect(status().isNotFound());
    }

    @Test
    void deletingWarehouseWithStockReturnsConflict() throws Exception {
        String productId = createProduct(uniqueSku());
        String warehouseId = createWarehouse(uniqueWarehouseCode(), true);
        receiveStock(warehouseId, productId, 5);

        mockMvc.perform(delete("/api/warehouses/{id}", warehouseId))
                .andExpect(status().isConflict());
    }
}
