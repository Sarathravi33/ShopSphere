package com.shopsphere.batchservice.trigger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.batchservice.settlement.SettlementJobParameters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.JobParametersInvalidException;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRestartException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * The authoritative trigger for the nightly settlement Job — see docs/adr/0027 for
 * why this, not {@link SettlementCronFallback}, is the primary path. Re-launching with
 * the same date's {@link SettlementJobParameters} is safe to attempt unconditionally:
 * Spring Batch's own {@code JobRepository} already makes a re-launch idempotent-ish —
 * a completed run refuses to rerun ({@link JobInstanceAlreadyCompleteException}), a
 * failed one resumes from its last committed chunk. That's simpler than
 * notification-service's manual Redis idempotency store (docs/adr/0021) precisely
 * because Spring Batch already tracks execution state itself.
 */
@Component
public class EndOfDayEventListener {

    private static final Logger log = LoggerFactory.getLogger(EndOfDayEventListener.class);

    private final JobLauncher jobLauncher;
    private final Job settlementJob;
    private final ObjectMapper objectMapper;

    public EndOfDayEventListener(JobLauncher jobLauncher, Job settlementJob, ObjectMapper objectMapper) {
        this.jobLauncher = jobLauncher;
        this.settlementJob = settlementJob;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = "${batch.settlement.end-of-day-events-topic:end-of-day-events}",
            groupId = "${spring.kafka.consumer.group-id}")
    public void onEndOfDay(String payload, Acknowledgment acknowledgment) throws Exception {
        EndOfDayEvent event = objectMapper.readValue(payload, EndOfDayEvent.class);
        try {
            JobExecution execution = jobLauncher.run(settlementJob, SettlementJobParameters.forDate(event.date(), null));
            log.info("Settlement job launched for {} via end-of-day event: status={}", event.date(), execution.getStatus());
        } catch (JobInstanceAlreadyCompleteException e) {
            log.info("Settlement for {} already completed — end-of-day event is a no-op", event.date());
        } catch (JobExecutionAlreadyRunningException e) {
            log.warn("Settlement for {} is already running — ignoring duplicate end-of-day event", event.date());
        } catch (JobRestartException | JobParametersInvalidException e) {
            log.error("Failed to launch settlement job for {}", event.date(), e);
        }
        acknowledgment.acknowledge();
    }
}
