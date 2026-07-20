package com.shopsphere.batchservice.settlement;

import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A second, non-chunk {@link Tasklet} step that runs after the chunk-oriented
 * settlement step completes — a Job composed of more than one step type, not just a
 * single chunk step. Summarizes the just-written settlement rows for this run into a
 * plain text report file; a real system might instead email this or push it to
 * object storage, out of scope here.
 */
public class SettlementReportTasklet implements Tasklet {

    private final JdbcTemplate batchJdbcTemplate;
    private final Path outputDir;
    private final String settlementRun;

    public SettlementReportTasklet(JdbcTemplate batchJdbcTemplate, Path outputDir, String settlementRun) {
        this.batchJdbcTemplate = batchJdbcTemplate;
        this.outputDir = outputDir;
        this.settlementRun = settlementRun;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws Exception {
        Long count = batchJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM settlement WHERE settlement_run = ?", Long.class, settlementRun);
        BigDecimal totalSettled = batchJdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(total_settled), 0) FROM settlement WHERE settlement_run = ?", BigDecimal.class, settlementRun);
        BigDecimal totalTax = batchJdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(tax_amount), 0) FROM settlement WHERE settlement_run = ?", BigDecimal.class, settlementRun);

        Files.createDirectories(outputDir);
        Path reportFile = outputDir.resolve("settlement-report-" + settlementRun + ".txt");
        String report = """
                Settlement run: %s
                Orders settled: %d
                Total tax:      %s
                Total settled:  %s
                """.formatted(settlementRun, count, totalTax, totalSettled);
        Files.writeString(reportFile, report);

        return RepeatStatus.FINISHED;
    }
}
