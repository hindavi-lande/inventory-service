package com.example.inventory;

import com.example.inventory.repository.ProductRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ProductControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ProductRepository productRepository;

    @BeforeEach
    void clearProducts() {
        productRepository.deleteAll();
    }

    private String productBody(String sku, String name, String category, int quantity, double price, int reorderLevel) {
        return """
                {
                  "sku": "%s",
                  "name": "%s",
                  "category": "%s",
                  "quantityInStock": %d,
                  "unitPrice": %s,
                  "reorderLevel": %d
                }
                """.formatted(sku, name, category, quantity, price, reorderLevel);
    }

    private String productBody(String sku, String name, int quantity) {
        return productBody(sku, name, "Hardware", quantity, 19.99, 5);
    }

    private String createProduct(String sku, String name, String category,
                                 int quantity, double price, int reorderLevel) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody(sku, name, category, quantity, price, reorderLevel)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode created = objectMapper.readTree(result.getResponse().getContentAsString());
        return created.get("id").asText();
    }

    @Test
    void createGetUpdateAndDeleteProduct() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody("SKU-1001", "Cordless Drill", 25)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value("SKU-1001"))
                .andExpect(jsonPath("$.quantityInStock").value(25))
                .andReturn();

        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsString());
        String id = created.get("id").asText();

        mockMvc.perform(get("/api/products/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Cordless Drill"));

        mockMvc.perform(put("/api/products/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody("SKU-1001", "Cordless Drill 18V", 30)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Cordless Drill 18V"))
                .andExpect(jsonPath("$.quantityInStock").value(30));

        mockMvc.perform(delete("/api/products/{id}", id))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/products/{id}", id))
                .andExpect(status().isNotFound());
    }

    @Test
    void duplicateSkuReturnsConflict() throws Exception {
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody("SKU-2002", "Safety Goggles", 10)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody("SKU-2002", "Another Product", 5)))
                .andExpect(status().isConflict());
    }

    @Test
    void invalidPayloadReturnsBadRequestWithFieldErrors() throws Exception {
        String invalid = """
                {
                  "sku": "bad sku",
                  "name": "",
                  "quantityInStock": -1,
                  "unitPrice": 5,
                  "reorderLevel": 2
                }
                """;

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.sku").exists())
                .andExpect(jsonPath("$.fieldErrors.name").exists())
                .andExpect(jsonPath("$.fieldErrors.quantityInStock").exists());
    }

    @Test
    void unknownProductReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/products/{id}", "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"))
                .andExpect(status().isNotFound());
    }

    @Test
    void listReturnsDefaultPageEnvelope() throws Exception {
        createProduct("SKU-3001", "Cordless Drill", "Hardware", 25, 99.99, 5);
        createProduct("SKU-3002", "Safety Goggles", "Safety", 10, 12.50, 4);
        createProduct("SKU-3003", "Work Gloves", "Safety", 3, 8.75, 6);

        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content", hasSize(3)));
    }

    @Test
    void defaultSortIsCreatedAtDescending() throws Exception {
        String firstId = createProduct("SKU-3101", "First", "Hardware", 10, 1.00, 2);
        Thread.sleep(10);
        String secondId = createProduct("SKU-3102", "Second", "Hardware", 10, 1.00, 2);

        MvcResult result = mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(secondId))
                .andExpect(jsonPath("$.content[1].id").value(firstId))
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        if (body.get("content").size() != 2) {
            throw new AssertionError("Expected two products");
        }
    }

    @Test
    void fullListReachableViaPageSize100() throws Exception {
        createProduct("SKU-3201", "Product A", "Hardware", 10, 1.00, 2);
        createProduct("SKU-3202", "Product B", "Hardware", 10, 2.00, 2);

        mockMvc.perform(get("/api/products").param("page", "0").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content", hasSize(2)));
    }

    @Test
    void searchMatchesNameOrSkuCaseInsensitively() throws Exception {
        createProduct("SKU-3301", "Cordless Drill", "Hardware", 25, 99.99, 5);
        createProduct("SKU-3302", "Safety Goggles", "Safety", 10, 12.50, 4);

        mockMvc.perform(get("/api/products").param("q", "DRILL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].sku").value("SKU-3301"));

        mockMvc.perform(get("/api/products").param("q", "sku-3302"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].name").value("Safety Goggles"));
    }

    @Test
    void blankOrWhitespaceQIsIgnored() throws Exception {
        createProduct("SKU-3401", "Cordless Drill", "Hardware", 25, 99.99, 5);
        createProduct("SKU-3402", "Safety Goggles", "Safety", 10, 12.50, 4);

        mockMvc.perform(get("/api/products").param("q", "   "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content", hasSize(2)));

        mockMvc.perform(get("/api/products").param("q", ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void categoryMatchesCaseInsensitivelyAndExactly() throws Exception {
        createProduct("SKU-3501", "Cordless Drill", "Hardware", 25, 99.99, 5);
        createProduct("SKU-3502", "Work Gloves", "hardware", 10, 12.50, 4);
        createProduct("SKU-3503", "Tool Belt", "Hardware Tools", 8, 30.00, 4);

        mockMvc.perform(get("/api/products").param("category", "HARDWARE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/products").param("category", "Hard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.content", hasSize(0)));
    }

    @Test
    void lowStockFilterMatchesQuantityAtOrBelowReorderLevel() throws Exception {
        createProduct("SKU-3601", "Low Item", "Hardware", 2, 10.00, 5);
        createProduct("SKU-3602", "At Threshold", "Hardware", 5, 10.00, 5);
        createProduct("SKU-3603", "Plenty", "Hardware", 20, 10.00, 5);

        mockMvc.perform(get("/api/products").param("lowStock", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/products").param("lowStock", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void combinedFiltersSortAndPaginationCompose() throws Exception {
        createProduct("SKU-3701", "Cordless Drill A", "Hardware", 2, 50.00, 5);
        createProduct("SKU-3702", "Cordless Drill B", "Hardware", 1, 20.00, 5);
        createProduct("SKU-3703", "Cordless Drill C", "Hardware", 4, 10.00, 5);
        createProduct("SKU-3704", "Cordless Drill D", "Hardware", 30, 5.00, 5);
        createProduct("SKU-3705", "Safety Drill", "Safety", 1, 15.00, 5);

        mockMvc.perform(get("/api/products")
                        .param("q", "drill")
                        .param("category", "hardware")
                        .param("lowStock", "true")
                        .param("page", "0")
                        .param("size", "2")
                        .param("sort", "unitPrice,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].sku").value("SKU-3703"))
                .andExpect(jsonPath("$.content[1].sku").value("SKU-3702"));

        mockMvc.perform(get("/api/products")
                        .param("q", "drill")
                        .param("category", "hardware")
                        .param("lowStock", "true")
                        .param("page", "1")
                        .param("size", "2")
                        .param("sort", "unitPrice,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].sku").value("SKU-3701"));
    }

    @Test
    void supportsValidSortFieldsAndDirections() throws Exception {
        createProduct("SKU-3801", "Zeta", "Hardware", 5, 30.00, 2);
        createProduct("SKU-3802", "Alpha", "Hardware", 10, 10.00, 2);
        createProduct("SKU-3803", "Beta", "Hardware", 1, 20.00, 2);

        mockMvc.perform(get("/api/products").param("sort", "name,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Alpha"))
                .andExpect(jsonPath("$.content[1].name").value("Beta"))
                .andExpect(jsonPath("$.content[2].name").value("Zeta"));

        mockMvc.perform(get("/api/products").param("sort", "unitPrice,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Zeta"))
                .andExpect(jsonPath("$.content[1].name").value("Beta"))
                .andExpect(jsonPath("$.content[2].name").value("Alpha"));

        mockMvc.perform(get("/api/products").param("sort", "quantityInStock,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Beta"))
                .andExpect(jsonPath("$.content[1].name").value("Zeta"))
                .andExpect(jsonPath("$.content[2].name").value("Alpha"));
    }

    @Test
    void paginationBoundariesAndNonexistentPageTotals() throws Exception {
        for (int i = 1; i <= 5; i++) {
            createProduct("SKU-390" + i, "Product " + i, "Hardware", 10, i * 1.0, 2);
        }

        mockMvc.perform(get("/api/products").param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.content", hasSize(2)));

        mockMvc.perform(get("/api/products").param("page", "2").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.totalElements").value(5));

        mockMvc.perform(get("/api/products").param("page", "10").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(10))
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));
    }

    @Test
    void invalidQueryParametersReturnBadRequestWithClearMessage() throws Exception {
        mockMvc.perform(get("/api/products").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("page")));

        mockMvc.perform(get("/api/products").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("100")));

        mockMvc.perform(get("/api/products").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("size")));

        mockMvc.perform(get("/api/products").param("sort", "secret,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Invalid sort field")));

        mockMvc.perform(get("/api/products").param("sort", "name,sideways"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Invalid sort direction")));

        mockMvc.perform(get("/api/products").param("sort", "shortfall,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Invalid sort field")));
    }

    @Test
    void lowStockReportReturnsOnlyLowStockWithShortfallOrderedDescending() throws Exception {
        createProduct("SKU-4001", "Low Small", "Hardware", 4, 10.00, 5);
        createProduct("SKU-4002", "Low Large", "Hardware", 1, 20.00, 9);
        createProduct("SKU-4003", "Plenty", "Hardware", 50, 30.00, 5);
        createProduct("SKU-4004", "At Threshold", "Safety", 3, 40.00, 3);

        mockMvc.perform(get("/api/inventory/low-stock"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.content[0].sku").value("SKU-4002"))
                .andExpect(jsonPath("$.content[0].shortfall").value(8))
                .andExpect(jsonPath("$.content[1].sku").value("SKU-4001"))
                .andExpect(jsonPath("$.content[1].shortfall").value(1))
                .andExpect(jsonPath("$.content[2].sku").value("SKU-4004"))
                .andExpect(jsonPath("$.content[2].shortfall").value(0));
    }

    @Test
    void lowStockReportSupportsFiltersSortingAndPagination() throws Exception {
        createProduct("SKU-4101", "Drill One", "Hardware", 2, 10.00, 6);
        createProduct("SKU-4102", "Drill Two", "Hardware", 1, 20.00, 10);
        createProduct("SKU-4103", "Drill Three", "Hardware", 3, 30.00, 4);
        createProduct("SKU-4104", "Goggles", "Safety", 0, 40.00, 9);
        createProduct("SKU-4105", "Drill Plenty", "Hardware", 30, 50.00, 5);

        mockMvc.perform(get("/api/inventory/low-stock")
                        .param("q", "drill")
                        .param("category", "HARDWARE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].sku").value("SKU-4102"))
                .andExpect(jsonPath("$.content[0].shortfall").value(9))
                .andExpect(jsonPath("$.content[1].sku").value("SKU-4101"))
                .andExpect(jsonPath("$.content[1].shortfall").value(4))
                .andExpect(jsonPath("$.content[2].sku").value("SKU-4103"))
                .andExpect(jsonPath("$.content[2].shortfall").value(1));

        mockMvc.perform(get("/api/inventory/low-stock")
                        .param("q", "drill")
                        .param("category", "hardware")
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].sku").value("SKU-4103"))
                .andExpect(jsonPath("$.content[0].shortfall").value(1));

        mockMvc.perform(get("/api/inventory/low-stock").param("sort", "name,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].sku").value("SKU-4104"))
                .andExpect(jsonPath("$.content[0].shortfall").value(9))
                .andExpect(jsonPath("$.content[1].sku").value("SKU-4101"))
                .andExpect(jsonPath("$.totalElements").value(4));
    }

    @Test
    void lowStockReportValidatesQueryParameters() throws Exception {
        mockMvc.perform(get("/api/inventory/low-stock").param("page", "-2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("page")));

        mockMvc.perform(get("/api/inventory/low-stock").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("100")));

        mockMvc.perform(get("/api/inventory/low-stock").param("sort", "unknown,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Invalid sort field")));

        mockMvc.perform(get("/api/inventory/low-stock").param("sort", "shortfall,up"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Invalid sort direction")));

        mockMvc.perform(get("/api/inventory/low-stock").param("page", "5").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }
}
