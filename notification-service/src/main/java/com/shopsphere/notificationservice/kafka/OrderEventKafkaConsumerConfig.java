package com.shopsphere.notificationservice.kafka;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * The retry/dead-letter configuration for {@link OrderEventNotificationListener} —
 * added after a real, live-simulated incident (docs/runbooks/incident-kafka-consumer-lag.md)
 * showed this listener previously had none, relying entirely on Spring Boot's
 * autoconfigured default: a bounded {@code FixedBackOff} (10 attempts total) with no
 * recoverer, after which a poisoned message is silently abandoned — the partition's
 * committed offset never advances, and no more errors are logged, so the failure goes
 * quiet rather than staying visible. A `kafka-consumer-groups.sh --describe` LAG check
 * is the only way to notice, since the error log itself stops growing once retries are
 * exhausted.
 *
 * <p>Unlike shipping-service's equivalent config (docs/adr/0019), no second
 * business-failure event is emitted alongside the DLT publish — this consumer reacts
 * to {@code order-events} by choreography (docs/adr/0023), with no Saga waiting on
 * its outcome to compensate; a dropped notification has nothing downstream that needs
 * to be told.
 */
@Configuration
public class OrderEventKafkaConsumerConfig {

    @Bean
    public DefaultErrorHandler orderEventErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${notification.kafka.listener.retry.max-attempts:3}") int maxAttempts,
            @Value("${notification.kafka.listener.retry.initial-interval-ms:300}") long initialIntervalMillis,
            @Value("${notification.kafka.listener.retry.multiplier:2.0}") double multiplier
    ) {
        ExponentialBackOff backOff = new ExponentialBackOff(initialIntervalMillis, multiplier);
        backOff.setMaxAttempts(maxAttempts);
        return new DefaultErrorHandler(new DeadLetterPublishingRecoverer(kafkaTemplate), backOff);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> orderEventListenerContainerFactory(
            ConsumerFactory<String, String> consumerFactory,
            DefaultErrorHandler orderEventErrorHandler
    ) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(orderEventErrorHandler);
        // A hand-built factory bean doesn't go through Spring Boot's
        // ConcurrentKafkaListenerContainerFactoryConfigurer, so spring.kafka.listener.*
        // properties (ack-mode in particular) are NOT applied automatically the way
        // they are for the autoconfigured default factory — set explicitly here.
        // Genuinely hit this: without it, the container silently reverted to the
        // default AckMode.BATCH, breaking the manual-ack-after-send guarantee
        // (docs/adr/0021) this listener depends on.
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        return factory;
    }
}
