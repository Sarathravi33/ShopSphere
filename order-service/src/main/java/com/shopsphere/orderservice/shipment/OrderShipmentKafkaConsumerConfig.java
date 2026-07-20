package com.shopsphere.orderservice.shipment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Retry/dead-letter configuration for {@link OrderShipmentEventListener} — same
 * pattern as shipping-service's {@code ShipmentKafkaConsumerConfig}, simpler here
 * since a failure processing a {@code shipment-events} message (a bug, not a business
 * outcome) has no further saga step to notify; landing on
 * {@code shipment-events.DLT} for manual investigation is sufficient. See
 * docs/adr/0019.
 */
@Configuration
public class OrderShipmentKafkaConsumerConfig {

    @Bean
    public DefaultErrorHandler shipmentEventsErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${order.kafka.shipment-events-listener.retry.max-attempts:3}") int maxAttempts,
            @Value("${order.kafka.shipment-events-listener.retry.initial-interval-ms:300}") long initialIntervalMillis,
            @Value("${order.kafka.shipment-events-listener.retry.multiplier:2.0}") double multiplier
    ) {
        ExponentialBackOff backOff = new ExponentialBackOff(initialIntervalMillis, multiplier);
        backOff.setMaxAttempts(maxAttempts);
        return new DefaultErrorHandler(new DeadLetterPublishingRecoverer(kafkaTemplate), backOff);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> shipmentEventsListenerContainerFactory(
            ConsumerFactory<String, String> consumerFactory,
            DefaultErrorHandler shipmentEventsErrorHandler
    ) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(shipmentEventsErrorHandler);
        return factory;
    }
}
