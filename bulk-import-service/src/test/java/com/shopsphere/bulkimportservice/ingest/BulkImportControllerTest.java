package com.shopsphere.bulkimportservice.ingest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exercises {@code POST /api/bulk-import/products} over real HTTP — the same
 * bounded-memory streaming path {@code NaiveVsStreamingImportOomTest} proves doesn't
 * OOM, here proven to actually persist rows end to end. Deliberately not {@code
 * @Transactional}: the writer thread {@link StreamingBulkCsvReader} spawns has its own
 * Hibernate session/transaction (thread-local, not the test method's), so rows are
 * genuinely committed and must be cleaned up manually in {@link #cleanUp()} — the same
 * pattern inventory-service's/cart-service's non-transactional concurrency tests use.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BulkImportControllerTest {

    private static final String SOURCE_FILE = "controller-test.csv";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StagedProductRowRepository repository;

    @Test
    void uploadStreamsAndPersistsEveryValidRowAndSkipsMalformedOnes() throws Exception {
        String csv = """
                sku,name,category,price,stockQuantity
                SKU-BULK-1,Bulk Test Product 1,electronics,19.99,10
                SKU-BULK-2,Bulk Test Product 2,electronics,29.99,5
                this-row-has-too-few-columns,oops
                SKU-BULK-3,Bulk Test Product 3,electronics,39.99,3
                """;
        MockMultipartFile file = new MockMultipartFile(
                "file", SOURCE_FILE, "text/csv", csv.getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/api/bulk-import/products").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rowsRead").value(4))
                .andExpect(jsonPath("$.rowsImported").value(3))
                .andExpect(jsonPath("$.rowsSkipped").value(1));

        List<StagedProductRow> staged = repository.findAll().stream()
                .filter(r -> SOURCE_FILE.equals(r.getSourceFile()))
                .toList();
        assertThat(staged).hasSize(3);
        assertThat(staged).extracting(StagedProductRow::getSku)
                .containsExactlyInAnyOrder("SKU-BULK-1", "SKU-BULK-2", "SKU-BULK-3");
    }

    @Test
    void emptyFileUploadIsRejectedWithValidationError() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "empty.csv", "text/csv", new byte[0]);
        mockMvc.perform(multipart("/api/bulk-import/products").file(file))
                .andExpect(status().isBadRequest());
    }

    @Test
    void recentStagedProductsReflectsWhatWasImported() throws Exception {
        String csv = "sku,name,category,price,stockQuantity\nSKU-RECENT-1,Recent Test Product,electronics,9.99,1\n";
        MockMultipartFile file = new MockMultipartFile(
                "file", "recent-test.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/bulk-import/products").file(file)).andExpect(status().isOk());

        mockMvc.perform(get("/api/bulk-import/staged-products").param("limit", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sku").exists());
    }

    @AfterEach
    void cleanUp() {
        repository.findAll().stream()
                .filter(r -> r.getSourceFile() != null && (
                        r.getSourceFile().equals(SOURCE_FILE)
                        || r.getSourceFile().equals("recent-test.csv")))
                .forEach(repository::delete);
    }
}
