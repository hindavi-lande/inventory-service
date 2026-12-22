package com.example.inventory;

import com.example.inventory.dto.ProductRequest;
import com.example.inventory.dto.ProductResponse;
import com.example.inventory.entity.Product;
import com.example.inventory.entity.StockLevel;
import com.example.inventory.entity.Warehouse;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.StockLevelRepository;
import com.example.inventory.repository.WarehouseRepository;
import com.example.inventory.service.ProductService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ExportControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ProductService productService;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private StockLevelRepository stockLevelRepository;

    @Autowired
    private ProductRepository productRepository;

    private MvcResult performExport(String... params) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/exports/stock");
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        MvcResult result = mockMvc.perform(request).andReturn();
        if (result.getRequest().isAsyncStarted()) {
            result.getAsyncResult(5000);
            result = mockMvc.perform(asyncDispatch(result)).andReturn();
        }
        return result;
    }

    @Test
    void exportReturnsCsvWithHeadersQuotingAndAvailableQuantity() throws Exception {
        ProductResponse created = productService.create(new ProductRequest(
                "EXP-CSV-1", "Widget, \"Large\"", "Tools", 20, new BigDecimal("9.99"), 5));
        Warehouse warehouse = warehouseRepository.findByCode("DEFAULT").orElseThrow();
        StockLevel level = stockLevelRepository
                .findByWarehouseIdAndProductId(warehouse.getId(), created.id())
                .orElseThrow();
        level.setQuantityReserved(3);
        stockLevelRepository.save(level);

        MvcResult result = performExport("format", "csv");
        assertEquals(200, result.getResponse().getStatus());
        String disposition = result.getResponse().getHeader("Content-Disposition");
        assertNotNull(disposition);
        assertTrue(disposition.contains("attachment"));

        String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(content.startsWith("sku,name,category,warehouseCode,quantityOnHand,"
                + "quantityReserved,available,unitPrice,reorderLevel"));
        assertTrue(content.contains("EXP-CSV-1,\"Widget, \"\"Large\"\"\",Tools,DEFAULT,20,3,17,9.99,5"));
    }

    @Test
    void unsupportedFormatReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/exports/stock").param("format", "json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void warehouseFilterLimitsExportedRows() throws Exception {
        ProductResponse created = productService.create(new ProductRequest(
                "EXP-WH-1", "Warehouse Product", "Hardware", 12, new BigDecimal("3.50"), 2));
        Warehouse second = warehouseRepository.findByCode("WH2")
                .orElseGet(() -> warehouseRepository.save(new Warehouse("WH2", "Warehouse Two")));
        Product product = productRepository.findById(created.id()).orElseThrow();
        stockLevelRepository.save(new StockLevel(second, product, 5, 0));

        MvcResult result = performExport("format", "csv", "warehouseCode", "WH2");
        assertEquals(200, result.getResponse().getStatus());
        String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(content.contains("EXP-WH-1,Warehouse Product,Hardware,WH2,5,0,5,3.50,2"));
        assertFalse(content.contains("EXP-WH-1,Warehouse Product,Hardware,DEFAULT"));
    }

    @Test
    void exportingEmptyWarehouseReturnsHeaderOnly() throws Exception {
        MvcResult result = performExport("format", "csv", "warehouseCode", "NO-SUCH-WH");
        assertEquals(200, result.getResponse().getStatus());
        String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8).trim();
        assertEquals("sku,name,category,warehouseCode,quantityOnHand,quantityReserved,available,unitPrice,reorderLevel",
                content);
    }

    @Test
    void allWarehouseRowsForSameSkuAreExportedAcrossBatchBoundaries() throws Exception {
        ProductResponse created = productService.create(new ProductRequest(
                "EXP-MULTI-1", "Multi Warehouse Product", "Hardware", 7, new BigDecimal("2.25"), 1));
        Product product = productRepository.findById(created.id()).orElseThrow();
        for (String code : new String[]{"WH2", "WH3"}) {
            Warehouse warehouse = warehouseRepository.findByCode(code)
                    .orElseGet(() -> warehouseRepository.save(new Warehouse(code, "Warehouse " + code)));
            stockLevelRepository.save(new StockLevel(warehouse, product, 4, 0));
        }

        MvcResult result = performExport("format", "csv");
        assertEquals(200, result.getResponse().getStatus());
        String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        long rows = content.lines().filter(line -> line.startsWith("EXP-MULTI-1,")).count();
        assertEquals(3, rows);
        assertTrue(content.contains("EXP-MULTI-1,Multi Warehouse Product,Hardware,DEFAULT,7,0,7,2.25,1"));
        assertTrue(content.contains("EXP-MULTI-1,Multi Warehouse Product,Hardware,WH2,4,0,4,2.25,1"));
        assertTrue(content.contains("EXP-MULTI-1,Multi Warehouse Product,Hardware,WH3,4,0,4,2.25,1"));
    }

}
