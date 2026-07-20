package com.shopsphere.orderservice.shipment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.orderservice.saga.OrderSagaOrchestrator;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Consumes {@code shipment-events} — the Saga's reaction to shipping-service's
 * eventual, asynchronous outcome (see docs/adr/0019). {@code concurrency} matches the
 * topic's partition count (3). Retry/backoff/dead-letter handling lives in
 * {@link OrderShipmentKafkaConsumerConfig}'s error handler, applied via
 * {@code containerFactory} — if this listener itself can't process a message after
 * retries (a bug, not a business outcome), it lands on {@code shipment-events.DLT}
 * for manual investigation rather than blocking the partition or being silently
 * dropped.
 */
@Component
public class OrderShipmentEventListener {

    private final OrderSagaOrchestrator orchestrator;
    private final ObjectMapper objectMapper;

    public OrderShipmentEventListener(OrderSagaOrchestrator orchestrator, ObjectMapper objectMapper) {
        this.orchestrator = orchestrator;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(
            topics = "${order.kafka.shipment-events-topic:shipment-events}",
            groupId = "${spring.kafka.consumer.group-id}",
            concurrency = "${order.kafka.shipment-events-listener.concurrency:3}",
            containerFactory = "shipmentEventsListenerContainerFactory"
    )
    public void onShipmentEvent(String payload) throws Exception {
        ShipmentEvent event = objectMapper.readValue(payload, ShipmentEvent.class);
        switch (event.status()) {
            case "CREATED" -> orchestrator.completeAfterShipmentCreated(event.orderId(), event.shipmentId(), event.trackingNumber());
            case "FAILED" -> orchestrator.compensateAfterShipmentFailure(event.orderId(), event.reason());
            default -> throw new IllegalArgumentException("Unknown shipment event status: " + event.status());
        }
    }
}
