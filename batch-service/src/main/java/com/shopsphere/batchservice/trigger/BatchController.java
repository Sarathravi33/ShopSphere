package com.shopsphere.batchservice.trigger;

import com.shopsphere.batchservice.settlement.SettlementJobParameters;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.JobParametersInvalidException;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRestartException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Manual triggers for all three Jobs, for demonstration and testing — the real
 * production triggers are {@link EndOfDayEventListener} (authoritative) and
 * {@link SettlementCronFallback} (fallback, off by default). See docs/adr/0027.
 */
@RestController
@RequestMapping("/api/batch")
@Tag(name = "Batch", description = "Manual settlement/price-update Job triggers and introspection — see EndOfDayEventListener for the real Kafka-driven trigger")
public class BatchController {

    private final JobLauncher jobLauncher;
    private final Job settlementJob;
    private final Job partitionedSettlementJob;
    private final Job bulkPriceUpdateJob;
    private final NamedParameterJdbcTemplate batchNamedJdbcTemplate;

    public BatchController(JobLauncher jobLauncher, Job settlementJob, Job partitionedSettlementJob,
                            Job bulkPriceUpdateJob, JdbcTemplate batchJdbcTemplate) {
        this.jobLauncher = jobLauncher;
        this.settlementJob = settlementJob;
        this.partitionedSettlementJob = partitionedSettlementJob;
        this.bulkPriceUpdateJob = bulkPriceUpdateJob;
        this.batchNamedJdbcTemplate = new NamedParameterJdbcTemplate(batchJdbcTemplate.getDataSource());
    }

    @PostMapping("/settlement/run")
    @Operation(summary = "Manually run the single-threaded settlement job for a date")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Job ran — see status/exitCode (may be FAILED if the date contains a poison row)"),
            @ApiResponse(responseCode = "409", description = "Already completed or already running for this date")
    })
    public JobRunSummary runSettlement(@RequestParam String date) {
        return launch(settlementJob, SettlementJobParameters.forDate(LocalDate.parse(date), null));
    }

    @PostMapping("/settlement/run-partitioned")
    @Operation(summary = "Manually run the order-id-range-partitioned settlement job for a date", description = "See docs/adr/0027 for the measured wall-clock comparison against the single-threaded job.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Job ran"),
            @ApiResponse(responseCode = "409", description = "Already completed or already running for this date")
    })
    public JobRunSummary runPartitionedSettlement(@RequestParam String date) {
        return launch(partitionedSettlementJob, SettlementJobParameters.forDate(LocalDate.parse(date), "partitioned"));
    }

    @PostMapping("/price-update/run")
    @Operation(summary = "Manually run the bulk price-update job over bulk-import-service's currently staged rows")
    @ApiResponses(@ApiResponse(responseCode = "200", description = "Job ran"))
    public JobRunSummary runPriceUpdate() {
        JobParameters params = new JobParametersBuilder().addLong("triggeredAt", System.nanoTime()).toJobParameters();
        return launch(bulkPriceUpdateJob, params);
    }

    @GetMapping("/settlement/{date}")
    @Operation(summary = "List settled orders for a date (introspection)")
    @ApiResponses(@ApiResponse(responseCode = "200", description = "OK"))
    public List<Map<String, Object>> settlementForDate(@PathVariable String date) {
        return batchNamedJdbcTemplate.queryForList(
                "SELECT order_id, customer_id, items_subtotal, tax_amount, total_settled, settlement_run, settled_at " +
                        "FROM settlement WHERE settlement_run LIKE :prefix ORDER BY order_id",
                new MapSqlParameterSource("prefix", date + "%"));
    }

    private JobRunSummary launch(Job job, JobParameters parameters) {
        try {
            JobExecution execution = jobLauncher.run(job, parameters);
            return toSummary(job.getName(), execution);
        } catch (JobInstanceAlreadyCompleteException | JobExecutionAlreadyRunningException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        } catch (JobRestartException | JobParametersInvalidException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    private static JobRunSummary toSummary(String jobName, JobExecution execution) {
        return new JobRunSummary(
                jobName,
                execution.getId(),
                execution.getStatus().toString(),
                execution.getExitStatus().getExitCode(),
                execution.getStartTime(),
                execution.getEndTime()
        );
    }
}
