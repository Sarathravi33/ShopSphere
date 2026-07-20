package com.shopsphere.shippingservice.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.shippingservice.shipment.ShipmentService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * The retry/dead-letter configuration for {@link ShipmentRequestListener} — separated
 * from the listener itself so the "how failures are handled" policy is one visible,
 * reviewable place rather than scattered annotation attributes. See docs/adr/0019 for
 * why the recoverer does two distinct things on exhausted retries: publish to the
 * dead-letter-topic (ops-level poison-message recovery) AND emit a business-level
 * {@code SHIPMENT_FAILED} event (what actually drives order-service's Saga
 * compensation) — the DLT alone doesn't reach order-service.
 */
@Configuration
public class ShipmentKafkaConsumerConfig {

    private static final Logger log = LoggerFactory.getLogger(ShipmentKafkaConsumerConfig.class);

    @Bean
    public DefaultErrorHandler shipmentRequestErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            ShipmentService shipmentService,
            ObjectMapper objectMapper,
            @Value("${shipping.kafka.listener.retry.max-attempts:3}") int maxAttempts,
            @Value("${shipping.kafka.listener.retry.initial-interval-ms:300}") long initialIntervalMillis,
            @Value("${shipping.kafka.listener.retry.multiplier:2.0}") double multiplier
    ) {
        ExponentialBackOff backOff = new ExponentialBackOff(initialIntervalMillis, multiplier);
        backOff.setMaxAttempts(maxAttempts);

        DeadLetterPublishingRecoverer deadLetterRecoverer = new DeadLetterPublishingRecoverer(kafkaTemplate);

        ConsumerRecordRecoverer recoverer = (record, exception) -> {
            emitShipmentFailedEvent(record, exception, shipmentService, objectMapper);
            deadLetterRecoverer.accept(record, exception);
        };

        return new DefaultErrorHandler(recoverer, backOff);
    }

    private void emitShipmentFailedEvent(
            ConsumerRecord<?, ?> record, Exception exception, ShipmentService shipmentService, ObjectMapper objectMapper
    ) {
        try {
            ShipmentRequestedEvent requested = objectMapper.readValue((String) record.value(), ShipmentRequestedEvent.class);
            String reason = exception.getCause() != null ? exception.getCause().getMessage() : exception.getMessage();
            shipmentService.recordFailure(requested.orderId(), requested.customerId(), reason);
        } catch (Exception parseFailure) {
            log.error("Could not parse a shipment-request bound for the dead-letter-topic — no SHIPMENT_FAILED event emitted", parseFailure);
        }
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> shipmentRequestListenerContainerFactory(
            ConsumerFactory<String, String> consumerFactory,
            DefaultErrorHandler shipmentRequestErrorHandler
    ) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(shipmentRequestErrorHandler);
        return factory;
    }
}
