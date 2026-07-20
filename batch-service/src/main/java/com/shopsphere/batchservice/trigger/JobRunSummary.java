package com.shopsphere.batchservice.trigger;

import java.time.LocalDateTime;

/** A JSON-safe projection of a JobExecution — the real thing carries internal Spring Batch types not worth serializing directly. */
public record JobRunSummary(String jobName, long executionId, String status, String exitCode, LocalDateTime startTime, LocalDateTime endTime) {
}
