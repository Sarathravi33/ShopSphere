package com.shopsphere.bulkimportservice.export;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

/**
 * Live HTTP-hittable version of the same 2x2 comparison
 * {@code OrderHistoryExportBenchmarkTest} proves with real measured numbers — see
 * docs/adr/0025. Small default {@code rowCount} to keep the demo endpoint responsive;
 * the real proof uses far larger counts in the test.
 */
@RestController
@RequestMapping("/api/bulk-import/order-history-export")
@Tag(name = "Order History Export", description = "Memory-mapped vs sequential-buffered writes, under sequential and random access patterns")
public class OrderHistoryExportController {

    private final OrderHistoryExportService exportService;

    public OrderHistoryExportController(OrderHistoryExportService exportService) {
        this.exportService = exportService;
    }

    @GetMapping("/benchmark")
    @Operation(summary = "Run all 4 write-strategy combinations and return real elapsed times", description = "SEQUENTIAL x {BUFFERED_STREAM, MEMORY_MAPPED} and RANDOM_ACCESS x {RANDOM_ACCESS_FILE, MEMORY_MAPPED}. See docs/adr/0025.")
    @ApiResponses(@ApiResponse(responseCode = "200", description = "OK"))
    public List<ExportBenchmarkResult> benchmark(@RequestParam(defaultValue = "20000") int rowCount) throws IOException {
        return List.of(
                exportService.writeSequentialBuffered(rowCount),
                exportService.writeSequentialMemoryMapped(rowCount),
                exportService.writeRandomAccessFile(rowCount),
                exportService.writeRandomAccessMemoryMapped(rowCount)
        );
    }
}
