package com.example.inventory;

import com.example.inventory.dto.LowStockProductResponse;
import com.example.inventory.entity.Product;
import com.example.inventory.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class InventoryControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ProductRepository productRepository;

    @BeforeEach
    void resetData() {
        productRepository.deleteAll();
    }

    private void persist(String sku, String name, String category,
                         int quantityInStock, String unitPrice, int reorderLevel) {
        productRepository.saveAndFlush(new Product(sku, name, category, quantityInStock,
                new BigDecimal(unitPrice), reorderLevel));
    }

    private void seedCatalog() {
        persist("SKU-2001", "Cordless Drill", "Hardware", 25, "79.99", 5);
        persist("SKU-2002", "Hammer", "Hardware", 3, "19.99", 5);
        persist("SKU-2003", "Safety Goggles", "Safety", 10, "12.50", 10);
        persist("SKU-2004", "Drill Bit Set", "Hardware", 0, "24.00", 8);
        persist("SKU-2005", "Cable Ties", "Office", 2, "4.50", 12);
        persist("SKU-2006", "Tape Measure", "Hardware", 51, "9.99", 50);
    }

    @Test
    void lowStockReturnsShortfallDescendingByDefault() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/inventory/low-stock"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku",
                        contains("SKU-2005", "SKU-2004", "SKU-2002", "SKU-2003")))
                .andExpect(jsonPath("$.content[*].shortfall", contains(10, 8, 2, 0)))
                .andExpect(jsonPath("$.content[0].quantityInStock").value(2))
                .andExpect(jsonPath("$.content[0].reorderLevel").value(12))
                .andExpect(jsonPath("$.content[0].name").value("Cable Ties"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void nonLowStockProductsAreExcluded() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/inventory/low-stock").param("q", "tape"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", empty()))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void qAndCategoryFiltersComposeWithLowStock() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/inventory/low-stock").param("q", "drill"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-2004")))
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/inventory/low-stock").param("category", "HARDWARE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-2004", "SKU-2002")))
                .andExpect(jsonPath("$.content[*].shortfall", contains(8, 2)))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void blankQAndCategoryAreIgnored() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/inventory/low-stock").param("q", "  ").param("category", "  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(4));
    }

    @Test
    void explicitSortByNameAscending() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/inventory/low-stock").param("sort", "name,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku",
                        contains("SKU-2005", "SKU-2004", "SKU-2002", "SKU-2003")));
    }

    @Test
    void explicitSortByShortfallAscending() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/inventory/low-stock").param("sort", "shortfall,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku",
                        contains("SKU-2003", "SKU-2002", "SKU-2004", "SKU-2005")))
                .andExpect(jsonPath("$.content[*].shortfall", contains(0, 2, 8, 10)));
    }

    @Test
    void paginationComposesWithShortfallOrdering() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/inventory/low-stock").param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-2002", "SKU-2003")))
                .andExpect(jsonPath("$.content[*].shortfall", contains(2, 0)))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void pageBeyondLastReturnsEmptyContent() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/inventory/low-stock").param("page", "5").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", empty()))
                .andExpect(jsonPath("$.page").value(5))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void invalidSortFieldReturnsBadRequest() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/inventory/low-stock").param("sort", "unknownField,desc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString("Unsupported sort field 'unknownField'")));
    }

    @Test
    void invalidSortDirectionReturnsBadRequest() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/inventory/low-stock").param("sort", "shortfall,up"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Unsupported sort direction 'up'")));
    }

    @Test
    void invalidPaginationReturnsBadRequest() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/inventory/low-stock").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("100")));

        mockMvc.perform(get("/api/inventory/low-stock").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("size")));

        mockMvc.perform(get("/api/inventory/low-stock").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("page")));

        mockMvc.perform(get("/api/inventory/low-stock").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("page")));
    }

    @Test
    void shortfallIsNeverNegative() {
        Product aboveReorderLevel = new Product("SKU-9001", "Overstocked", "Hardware",
                20, new BigDecimal("5.00"), 5);

        LowStockProductResponse response = LowStockProductResponse.from(aboveReorderLevel);

        assertEquals(0, response.shortfall());
        assertEquals(20, response.quantityInStock());
        assertEquals(5, response.reorderLevel());
    }
}
