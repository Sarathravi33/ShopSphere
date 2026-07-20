package com.shopsphere.shippingservice.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.shippingservice.shipment.ShipmentService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Consumes {@code shipment-requests} — the Saga's final step, run asynchronously (see
 * docs/adr/0014, docs/adr/0019) rather than as a synchronous call from
 * order-service. {@code concurrency} matches the topic's partition count (3); more
 * listener threads than partitions would just sit idle. Retry/backoff/dead-letter
 * handling lives in {@link ShipmentKafkaConsumerConfig}'s error handler, applied via
 * {@code containerFactory}, not here — this method itself just does the work and lets
 * exceptions propagate to that handler.
 */
@Component
public class ShipmentRequestListener {

    static final String SIMULATE_FAILURE_MARKER = "SIMULATE-SHIPPING-FAILURE";

    private final ShipmentService shipmentService;
    private final ObjectMapper objectMapper;

    public ShipmentRequestListener(ShipmentService shipmentService, ObjectMapper objectMapper) {
        this.shipmentService = shipmentService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(
            topics = "${shipping.kafka.shipment-requests-topic}",
            groupId = "${spring.kafka.consumer.group-id}",
            concurrency = "${shipping.kafka.listener.concurrency}",
            containerFactory = "shipmentRequestListenerContainerFactory"
    )
    public void onShipmentRequested(String payload) throws Exception {
        ShipmentRequestedEvent event = objectMapper.readValue(payload, ShipmentRequestedEvent.class);
        if (event.customerId() != null && event.customerId().contains(SIMULATE_FAILURE_MARKER)) {
            throw new SimulatedCarrierException("Simulated carrier outage for order " + event.orderId());
        }
        shipmentService.createShipment(event.orderId(), event.customerId());
    }
}
