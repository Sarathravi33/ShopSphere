package com.shopsphere.bulkimportservice.ingest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Merchant bulk product upload — always routed through {@link BulkProductImportService}'s
 * bounded-memory streaming path (docs/adr/0024). There is deliberately no endpoint for
 * {@link NaiveBulkCsvReader} — its only purpose is the documented OOM reproduction in
 * {@code NaiveVsStreamingImportOomTest}, not a feature to expose over HTTP.
 */
@RestController
@RequestMapping("/api/bulk-import")
@Tag(name = "Bulk Import", description = "Merchant bulk product CSV upload (streaming, bounded memory) and staged-row introspection")
public class BulkImportController {

    private final BulkProductImportService importService;
    private final StagedProductRowRepository repository;

    public BulkImportController(BulkProductImportService importService, StagedProductRowRepository repository) {
        this.importService = importService;
        this.repository = repository;
    }

    @PostMapping(value = "/products", consumes = "multipart/form-data")
    @Operation(summary = "Upload a bulk product CSV", description = "Streamed line-by-line with backpressure into staged_product_row — never loads the whole file into memory. See docs/adr/0024.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Import completed — see rowsRead/rowsImported/rowsSkipped/elapsedMillis"),
            @ApiResponse(responseCode = "400", description = "No file supplied or file unreadable")
    })
    public ImportStats upload(@RequestParam("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "file must not be empty");
        }
        Path tempFile = Files.createTempFile("bulk-import-upload-", ".csv");
        try {
            file.transferTo(tempFile);
            return importService.importStreaming(tempFile, file.getOriginalFilename());
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @GetMapping("/staged-products")
    @Operation(summary = "List recently staged product rows (most recent first)")
    @ApiResponses(@ApiResponse(responseCode = "200", description = "OK"))
    public List<StagedProductRowView> recentStagedProducts(@RequestParam(defaultValue = "50") int limit) {
        return repository.findAllByOrderByIdDesc(PageRequest.of(0, limit)).stream()
                .map(StagedProductRowView::from)
                .toList();
    }
}
