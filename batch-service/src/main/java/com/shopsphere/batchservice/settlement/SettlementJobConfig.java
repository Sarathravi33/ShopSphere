package com.shopsphere.batchservice.settlement;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.partition.support.Partitioner;
import org.springframework.batch.core.partition.support.TaskExecutorPartitionHandler;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.database.JdbcBatchItemWriter;
import org.springframework.batch.item.database.JdbcCursorItemReader;
import org.springframework.batch.item.database.builder.JdbcCursorItemReaderBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;

/**
 * Two Jobs sharing the same reader SQL/processor/writer logic — {@code settlementJob}
 * (single-threaded) and {@code partitionedSettlementJob} (order-id-range partitioned,
 * see {@link OrderIdRangePartitioner}) — specifically so the two can be benchmarked
 * against each other on identical data. Neither Job uses a {@code RunIdIncrementer}:
 * the same {@code fromDate}/{@code toDate}/{@code settlementRun} job parameters
 * identify the same {@code JobInstance}, which is what makes restart-from-last-
 * committed-chunk possible after a failure — an incrementer would make every launch a
 * new instance, and a failed instance could never be resumed. See docs/adr/0026.
 *
 * <p>Every bean that reads a job parameter or the partition's {@code
 * stepExecutionContext} must be genuinely {@link StepScope @StepScope} (Spring
 * Batch's own scope, backed by a deferred CGLIB proxy) — a generic prototype scope
 * would try to resolve the {@code #{jobParameters[...]}} SpEL expression at
 * container-startup bean-creation time, before any job execution exists to supply it.
 */
@Configuration
public class SettlementJobConfig {

    private final JobRepository jobRepository;
    private final PlatformTransactionManager transactionManager;
    private final DataSource orderSourceDataSource;
    private final DataSource batchDataSource;
    private final int chunkSize;
    private final int partitionGridSize;
    private final Path reportOutputDir;

    public SettlementJobConfig(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            @Qualifier("orderSourceDataSource") DataSource orderSourceDataSource,
            @Qualifier("batchDataSource") DataSource batchDataSource,
            @Value("${batch.settlement.chunk-size:50}") int chunkSize,
            @Value("${batch.settlement.partition-grid-size:4}") int partitionGridSize,
            @Value("${batch.settlement.report-output-dir:./batch-service-reports}") String reportOutputDir
    ) {
        this.jobRepository = jobRepository;
        this.transactionManager = transactionManager;
        this.orderSourceDataSource = orderSourceDataSource;
        this.batchDataSource = batchDataSource;
        this.chunkSize = chunkSize;
        this.partitionGridSize = partitionGridSize;
        this.reportOutputDir = Path.of(reportOutputDir);
    }

    private static final String SETTLEMENT_SELECT_SQL = """
            SELECT o.id, o.customer_id, o.expedited, o.created_at,
                   COALESCE(SUM(oi.quantity * oi.unit_price), 0) AS items_subtotal
            FROM orders o
            LEFT JOIN order_items oi ON oi.order_id = o.id
            WHERE o.created_at >= ? AND o.created_at < ?
            GROUP BY o.id, o.customer_id, o.expedited, o.created_at
            ORDER BY o.id""";

    private static final String SETTLEMENT_SELECT_BY_ID_RANGE_SQL = """
            SELECT o.id, o.customer_id, o.expedited, o.created_at,
                   COALESCE(SUM(oi.quantity * oi.unit_price), 0) AS items_subtotal
            FROM orders o
            LEFT JOIN order_items oi ON oi.order_id = o.id
            WHERE o.created_at >= ? AND o.created_at < ? AND o.id BETWEEN ? AND ?
            GROUP BY o.id, o.customer_id, o.expedited, o.created_at
            ORDER BY o.id""";

    @Bean
    @StepScope
    public JdbcCursorItemReader<OrderSettlementInput> settlementReader(
            @Value("#{jobParameters['fromDate']}") String fromDate,
            @Value("#{jobParameters['toDate']}") String toDate
    ) {
        Instant from = Instant.parse(fromDate);
        Instant to = Instant.parse(toDate);
        return new JdbcCursorItemReaderBuilder<OrderSettlementInput>()
                .name("settlementReader")
                .dataSource(orderSourceDataSource)
                .sql(SETTLEMENT_SELECT_SQL)
                .preparedStatementSetter(ps -> {
                    ps.setTimestamp(1, Timestamp.from(from));
                    ps.setTimestamp(2, Timestamp.from(to));
                })
                .rowMapper(new OrderSettlementRowMapper())
                .build();
    }

    @Bean
    @StepScope
    public JdbcCursorItemReader<OrderSettlementInput> partitionedSettlementReader(
            @Value("#{jobParameters['fromDate']}") String fromDate,
            @Value("#{jobParameters['toDate']}") String toDate,
            @Value("#{stepExecutionContext['minId']}") Long minId,
            @Value("#{stepExecutionContext['maxId']}") Long maxId
    ) {
        Instant from = Instant.parse(fromDate);
        Instant to = Instant.parse(toDate);
        return new JdbcCursorItemReaderBuilder<OrderSettlementInput>()
                .name("partitionedSettlementReader")
                .dataSource(orderSourceDataSource)
                .sql(SETTLEMENT_SELECT_BY_ID_RANGE_SQL)
                .preparedStatementSetter(ps -> {
                    ps.setTimestamp(1, Timestamp.from(from));
                    ps.setTimestamp(2, Timestamp.from(to));
                    ps.setLong(3, minId);
                    ps.setLong(4, maxId);
                })
                .rowMapper(new OrderSettlementRowMapper())
                .build();
    }

    @Bean
    @StepScope
    public SettlementTaxProcessor settlementProcessor(
            @Value("${batch.settlement.tax-rate:0.08}") double taxRate,
            @Value("${batch.settlement.simulated-processing-delay-ms:5}") long simulatedProcessingDelayMs,
            @Value("#{jobParameters['settlementRun']}") String settlementRun
    ) {
        return new SettlementTaxProcessor(taxRate, simulatedProcessingDelayMs, settlementRun);
    }

    @Bean
    public JdbcBatchItemWriter<SettledOrder> settlementWriter() {
        JdbcBatchItemWriter<SettledOrder> writer = new JdbcBatchItemWriter<>();
        writer.setDataSource(batchDataSource);
        writer.setSql("""
                INSERT INTO settlement (order_id, customer_id, items_subtotal, tax_amount, total_settled, settlement_run)
                VALUES (?, ?, ?, ?, ?, ?)""");
        writer.setItemPreparedStatementSetter((item, ps) -> {
            ps.setLong(1, item.orderId());
            ps.setString(2, item.customerId());
            ps.setBigDecimal(3, item.itemsSubtotal());
            ps.setBigDecimal(4, item.taxAmount());
            ps.setBigDecimal(5, item.totalSettled());
            ps.setString(6, item.settlementRun());
        });
        writer.afterPropertiesSet();
        return writer;
    }

    @Bean
    @StepScope
    public SettlementReportTasklet settlementReportTasklet(@Value("#{jobParameters['settlementRun']}") String settlementRun) {
        return new SettlementReportTasklet(new JdbcTemplate(batchDataSource), reportOutputDir, settlementRun);
    }

    @Bean
    @StepScope
    public Partitioner orderIdRangePartitioner(
            @Value("#{jobParameters['fromDate']}") String fromDate,
            @Value("#{jobParameters['toDate']}") String toDate
    ) {
        return new OrderIdRangePartitioner(new JdbcTemplate(orderSourceDataSource), Instant.parse(fromDate), Instant.parse(toDate));
    }

    @Bean
    public Step settlementStep() {
        return new StepBuilder("settlementStep", jobRepository)
                .<OrderSettlementInput, SettledOrder>chunk(chunkSize, transactionManager)
                .reader(settlementReader(null, null))
                .processor(settlementProcessor(0, 0, null))
                .writer(settlementWriter())
                .build();
    }

    @Bean
    public Step settlementWorkerStep() {
        return new StepBuilder("settlementWorkerStep", jobRepository)
                .<OrderSettlementInput, SettledOrder>chunk(chunkSize, transactionManager)
                .reader(partitionedSettlementReader(null, null, null, null))
                .processor(settlementProcessor(0, 0, null))
                .writer(settlementWriter())
                .build();
    }

    @Bean
    public Step partitionedSettlementStep() {
        TaskExecutorPartitionHandler partitionHandler = new TaskExecutorPartitionHandler();
        partitionHandler.setStep(settlementWorkerStep());
        partitionHandler.setGridSize(partitionGridSize);
        partitionHandler.setTaskExecutor(new SimpleAsyncTaskExecutor("settlement-partition-"));

        return new StepBuilder("partitionedSettlementStep", jobRepository)
                .partitioner("settlementWorkerStep", orderIdRangePartitioner(null, null))
                .partitionHandler(partitionHandler)
                .build();
    }

    @Bean
    public Step settlementReportStep() {
        return new StepBuilder("settlementReportStep", jobRepository)
                .tasklet(settlementReportTasklet(null), transactionManager)
                .build();
    }

    @Bean
    public Job settlementJob() {
        return new JobBuilder("settlementJob", jobRepository)
                .start(settlementStep())
                .next(settlementReportStep())
                .build();
    }

    @Bean
    public Job partitionedSettlementJob() {
        return new JobBuilder("partitionedSettlementJob", jobRepository)
                .start(partitionedSettlementStep())
                .next(settlementReportStep())
                .build();
    }
}
