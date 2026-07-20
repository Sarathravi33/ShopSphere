package com.shopsphere.batchservice.trigger;

import com.shopsphere.batchservice.settlement.SettlementJobParameters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.JobParametersInvalidException;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRestartException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * A cron-triggered fallback for the settlement Job (settles "yesterday" on a nightly
 * schedule) — off by default ({@code batch.settlement.cron-trigger-enabled: false})
 * specifically so {@link EndOfDayEventListener} stays the sole, distinguishable
 * trigger path in this exercise's tests/logs. In a real deployment this would be
 * enabled as a safety net for a missed Kafka event, not a replacement for the
 * event-driven path — see docs/adr/0027. Re-launching an already-settled date is a
 * safe no-op for the same reason described on {@link EndOfDayEventListener}.
 */
@Component
public class SettlementCronFallback {

    private static final Logger log = LoggerFactory.getLogger(SettlementCronFallback.class);

    private final JobLauncher jobLauncher;
    private final Job settlementJob;
    private final boolean enabled;

    public SettlementCronFallback(
            JobLauncher jobLauncher,
            Job settlementJob,
            @Value("${batch.settlement.cron-trigger-enabled:false}") boolean enabled
    ) {
        this.jobLauncher = jobLauncher;
        this.settlementJob = settlementJob;
        this.enabled = enabled;
    }

    @Scheduled(cron = "${batch.settlement.cron-trigger-expression:0 0 2 * * *}")
    public void runNightly() throws JobRestartException, JobParametersInvalidException {
        triggerFor(LocalDate.now(java.time.ZoneOffset.UTC).minusDays(1));
    }

    void triggerFor(LocalDate date) throws JobRestartException, JobParametersInvalidException {
        if (!enabled) {
            log.debug("Cron fallback is disabled — event-driven trigger is authoritative, skipping {}", date);
            return;
        }
        try {
            jobLauncher.run(settlementJob, SettlementJobParameters.forDate(date, null));
        } catch (JobInstanceAlreadyCompleteException | JobExecutionAlreadyRunningException e) {
            log.info("Cron fallback for {} was a no-op: {}", date, e.getMessage());
        }
    }
}
