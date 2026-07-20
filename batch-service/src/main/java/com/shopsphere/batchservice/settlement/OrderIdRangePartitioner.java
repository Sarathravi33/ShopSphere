package com.shopsphere.batchservice.settlement;

import org.springframework.batch.core.partition.support.Partitioner;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The concept checklist's example was partitioning "by region" — order-service's
 * actual {@code orders} table has no region column, and adding one purely to serve
 * this downstream reporting job would mean modifying another service's domain model
 * for this job's convenience. Order-id-range partitioning is the standard Spring
 * Batch textbook substitute (splitting a contiguous key space into N ranges) and
 * preserves the actual concept under test — a partitioned step processed by
 * independent worker threads — without inventing a fake business dimension. See
 * docs/adr/0027.
 */
public class OrderIdRangePartitioner implements Partitioner {

    private final JdbcTemplate orderJdbcTemplate;
    private final Instant fromDate;
    private final Instant toDate;

    public OrderIdRangePartitioner(JdbcTemplate orderJdbcTemplate, Instant fromDate, Instant toDate) {
        this.orderJdbcTemplate = orderJdbcTemplate;
        this.fromDate = fromDate;
        this.toDate = toDate;
    }

    @Override
    public Map<String, ExecutionContext> partition(int gridSize) {
        Long minId = orderJdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM orders WHERE created_at >= ? AND created_at < ?",
                Long.class, Timestamp.from(fromDate), Timestamp.from(toDate));
        Long maxId = orderJdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM orders WHERE created_at >= ? AND created_at < ?",
                Long.class, Timestamp.from(fromDate), Timestamp.from(toDate));

        Map<String, ExecutionContext> partitions = new LinkedHashMap<>();
        if (minId == null || maxId == null) {
            partitions.put("partition0", emptyRangeContext());
            return partitions;
        }

        long range = maxId - minId + 1;
        long targetSize = Math.max(1, (range + gridSize - 1) / gridSize);
        long start = minId;
        int i = 0;
        while (start <= maxId) {
            long end = Math.min(start + targetSize - 1, maxId);
            ExecutionContext context = new ExecutionContext();
            context.putLong("minId", start);
            context.putLong("maxId", end);
            partitions.put("partition" + i, context);
            start = end + 1;
            i++;
        }
        return partitions;
    }

    private static ExecutionContext emptyRangeContext() {
        ExecutionContext context = new ExecutionContext();
        context.putLong("minId", 0);
        context.putLong("maxId", -1);
        return context;
    }
}
