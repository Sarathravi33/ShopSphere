package com.shopsphere.bulkimportservice.export;

/** One export strategy's real measured result — {@code writePattern} is SEQUENTIAL or RANDOM_ACCESS, {@code strategy} is BUFFERED_STREAM, MEMORY_MAPPED, or RANDOM_ACCESS_FILE. */
public record ExportBenchmarkResult(String writePattern, String strategy, int rowCount, long elapsedMillis) {
}
