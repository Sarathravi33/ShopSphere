package com.shopsphere.batchservice.settlement;

import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** Builds the JobParameters both settlement Jobs share — used by the REST controller, the Kafka trigger, and tests, so all three agree on the parameter keys. */
public final class SettlementJobParameters {

    private SettlementJobParameters() {
    }

    public static JobParameters forDate(LocalDate date, String runSuffix) {
        Instant from = date.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        String settlementRun = runSuffix == null || runSuffix.isBlank() ? date.toString() : date + "-" + runSuffix;
        return new JobParametersBuilder()
                .addString("fromDate", from.toString())
                .addString("toDate", to.toString())
                .addString("settlementRun", settlementRun)
                .toJobParameters();
    }
}
