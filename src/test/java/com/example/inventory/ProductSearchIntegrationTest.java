package com.example.inventory;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ProductSearchIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ProductRepository productRepository;

    @BeforeEach
    void resetData() {
        productRepository.deleteAll();
    }

    private Product persist(String sku, String name, String category,
                            int quantityInStock, String unitPrice, int reorderLevel) {
        Product product = new Product(sku, name, category, quantityInStock,
                new BigDecimal(unitPrice), reorderLevel);
        return productRepository.saveAndFlush(product);
    }

    private void seedCatalog() {
        persist("SKU-1001", "Cordless Drill", "Hardware", 25, "79.99", 5);
        persist("SKU-1002", "Hammer", "Hardware", 3, "19.99", 5);
        persist("SKU-1003", "Safety Goggles", "Safety", 10, "12.50", 10);
        persist("SKU-1004", "Drill Bit Set", "Hardware", 0, "24.00", 8);
        persist("SKU-1005", "Cable Ties", "Office", 50, "4.50", 10);
    }

    @Test
    void qMatchesNameAsCaseInsensitiveSubstring() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("q", "DrIlL").param("sort", "name,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-1001", "SKU-1004")))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void qMatchesSkuAsCaseInsensitiveSubstring() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("q", "sku-1003"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-1003")))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void qWildcardCharactersAreTreatedLiterally() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("q", "%"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", empty()))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void blankQIsIgnored() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("q", "   "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void categoryFilterIsExactAndCaseInsensitive() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("category", "HARDWARE").param("sort", "name,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-1001", "SKU-1004", "SKU-1002")))
                .andExpect(jsonPath("$.totalElements").value(3));

        mockMvc.perform(get("/api/products").param("category", "Hard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", empty()))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void blankCategoryIsIgnored() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("category", "  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(5));
    }

    @Test
    void lowStockTrueReturnsProductsAtOrBelowReorderLevel() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("lowStock", "true").param("sort", "sku,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-1002", "SKU-1003", "SKU-1004")))
                .andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void lowStockFalseReturnsProductsAboveReorderLevel() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("lowStock", "false").param("sort", "sku,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-1001", "SKU-1005")))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void defaultSortIsCreatedAtDescending() throws Exception {
        Product first = persist("SKU-3001", "First", "Hardware", 10, "1.00", 5);
        Thread.sleep(30);
        Product second = persist("SKU-3002", "Second", "Hardware", 10, "1.00", 5);
        Thread.sleep(30);
        Product third = persist("SKU-3003", "Third", "Hardware", 10, "1.00", 5);

        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku",
                        contains(third.getSku(), second.getSku(), first.getSku())))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void explicitSortsByQuantityDescendingAndUnitPriceAscending() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("sort", "quantityInStock,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku",
                        contains("SKU-1005", "SKU-1001", "SKU-1003", "SKU-1002", "SKU-1004")));

        mockMvc.perform(get("/api/products").param("sort", "unitPrice,ASC"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku",
                        contains("SKU-1005", "SKU-1003", "SKU-1002", "SKU-1004", "SKU-1001")));
    }

    @Test
    void sortDirectionIsCaseInsensitive() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("sort", "name,DESC"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].sku").value("SKU-1003"));
    }

    @Test
    void invalidSortFieldReturnsBadRequest() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("sort", "colour,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString("Unsupported sort field 'colour'")));
    }

    @Test
    void shortfallSortIsNotAllowedOnProductSearch() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("sort", "shortfall,desc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Unsupported sort field 'shortfall'")));
    }

    @Test
    void invalidSortDirectionReturnsBadRequest() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("sort", "name,sideways"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString("Unsupported sort direction 'sideways'")));
    }

    @Test
    void sizeGreaterThanOneHundredReturnsBadRequest() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("size")))
                .andExpect(jsonPath("$.message", containsString("100")));
    }

    @Test
    void sizeLessThanOneReturnsBadRequest() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("size")));
    }

    @Test
    void negativePageReturnsBadRequest() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("page")));
    }

    @Test
    void nonNumericPageAndNonBooleanLowStockReturnBadRequest() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("page")))
                .andExpect(jsonPath("$.message", containsString("abc")));

        mockMvc.perform(get("/api/products").param("lowStock", "maybe"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("lowStock")))
                .andExpect(jsonPath("$.message", containsString("maybe")));
    }

    @Test
    void paginationSplitsFilteredResults() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("sort", "sku,asc")
                        .param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-1001", "SKU-1002")))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));

        mockMvc.perform(get("/api/products").param("sort", "sku,asc")
                        .param("page", "2").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-1005")))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));
    }

    @Test
    void pageBeyondLastReturnsEmptyContentWithAccurateTotals() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("page", "5").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", empty()))
                .andExpect(jsonPath("$.page").value(5))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));
    }

    @Test
    void filtersAreAppliedBeforePagination() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("q", "drill").param("lowStock", "true")
                        .param("sort", "name,asc").param("page", "0").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-1004")))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));

        mockMvc.perform(get("/api/products").param("category", "Hardware").param("lowStock", "true")
                        .param("sort", "name,asc").param("page", "0").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-1004")))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void combinedFiltersReturnIntersection() throws Exception {
        seedCatalog();

        mockMvc.perform(get("/api/products").param("q", "drill").param("category", "hardware")
                        .param("lowStock", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sku", contains("SKU-1004")))
                .andExpect(jsonPath("$.totalElements").value(1));
    }
}
