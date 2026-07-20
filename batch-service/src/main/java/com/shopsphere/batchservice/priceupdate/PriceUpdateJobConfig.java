package com.shopsphere.batchservice.priceupdate;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.database.JdbcBatchItemWriter;
import org.springframework.batch.item.database.JdbcCursorItemReader;
import org.springframework.batch.item.database.builder.JdbcCursorItemReaderBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

/**
 * Reads bulk-import-service's staged rows (Phase 9) and writes a markup-applied
 * snapshot into batch-service's OWN {@code product_price_snapshot} table via a real
 * chunked JDBC batch write ({@code JdbcBatchItemWriter}, an upsert) — the "large
 * volume updates" concept, proven with a genuinely large synthetic dataset in
 * {@code PriceUpdateJobThroughputTest} rather than a handful of rows. Deliberately
 * does NOT write into catalog-service's real {@code products} table — see
 * docs/adr/0026 for why that's a distinct, out-of-scope step.
 *
 * <p>Unlike the settlement jobs, every launch of this one is meant to be a fresh
 * {@code JobInstance} reprocessing the full current backlog of staged rows (an
 * upsert, so reprocessing is idempotent) — the caller supplies a unique
 * {@code triggeredAt} job parameter per launch rather than relying on a
 * {@code RunIdIncrementer}, since there's no specific failed run to resume here.
 */
@Configuration
public class PriceUpdateJobConfig {

    private final JobRepository jobRepository;
    private final PlatformTransactionManager transactionManager;
    private final DataSource bulkImportSourceDataSource;
    private final DataSource batchDataSource;
    private final int chunkSize;
    private final double markupFactor;

    public PriceUpdateJobConfig(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            @Qualifier("bulkImportSourceDataSource") DataSource bulkImportSourceDataSource,
            @Qualifier("batchDataSource") DataSource batchDataSource,
            @Value("${batch.price-update.chunk-size:1000}") int chunkSize,
            @Value("${batch.price-update.markup-factor:1.05}") double markupFactor
    ) {
        this.jobRepository = jobRepository;
        this.transactionManager = transactionManager;
        this.bulkImportSourceDataSource = bulkImportSourceDataSource;
        this.batchDataSource = batchDataSource;
        this.chunkSize = chunkSize;
        this.markupFactor = markupFactor;
    }

    @Bean
    public JdbcCursorItemReader<StagedPriceUpdateInput> priceUpdateReader() {
        return new JdbcCursorItemReaderBuilder<StagedPriceUpdateInput>()
                .name("priceUpdateReader")
                .dataSource(bulkImportSourceDataSource)
                .sql("SELECT sku, name, category, price FROM staged_product_row ORDER BY id")
                .rowMapper(new StagedPriceUpdateRowMapper())
                .build();
    }

    @Bean
    public PriceMarkupProcessor priceMarkupProcessor() {
        return new PriceMarkupProcessor(markupFactor);
    }

    @Bean
    public JdbcBatchItemWriter<ProductPriceSnapshotRecord> priceSnapshotWriter() {
        JdbcBatchItemWriter<ProductPriceSnapshotRecord> writer = new JdbcBatchItemWriter<>();
        writer.setDataSource(batchDataSource);
        writer.setSql("""
                INSERT INTO product_price_snapshot (sku, name, category, old_price, new_price, updated_at)
                VALUES (?, ?, ?, ?, ?, now())
                ON CONFLICT (sku) DO UPDATE SET
                    name = EXCLUDED.name, category = EXCLUDED.category,
                    old_price = EXCLUDED.old_price, new_price = EXCLUDED.new_price, updated_at = now()""");
        writer.setItemPreparedStatementSetter((item, ps) -> {
            ps.setString(1, item.sku());
            ps.setString(2, item.name());
            ps.setString(3, item.category());
            ps.setBigDecimal(4, item.oldPrice());
            ps.setBigDecimal(5, item.newPrice());
        });
        writer.afterPropertiesSet();
        return writer;
    }

    @Bean
    public Step priceUpdateStep() {
        return new StepBuilder("priceUpdateStep", jobRepository)
                .<StagedPriceUpdateInput, ProductPriceSnapshotRecord>chunk(chunkSize, transactionManager)
                .reader(priceUpdateReader())
                .processor(priceMarkupProcessor())
                .writer(priceSnapshotWriter())
                .build();
    }

    @Bean
    public Job bulkPriceUpdateJob() {
        return new JobBuilder("bulkPriceUpdateJob", jobRepository)
                .start(priceUpdateStep())
                .build();
    }
}
