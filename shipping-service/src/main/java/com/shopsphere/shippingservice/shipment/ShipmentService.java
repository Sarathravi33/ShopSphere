package com.shopsphere.shippingservice.shipment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.shippingservice.kafka.ShipmentEvent;
import com.shopsphere.shippingservice.outbox.ShipmentOutboxEvent;
import com.shopsphere.shippingservice.outbox.ShipmentOutboxEventRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The local-transaction boundary for shipment creation/failure/cancellation — each
 * method here writes its {@code shipments} row (if any) and its
 * {@link ShipmentOutboxEvent} row atomically, same pattern as order-service's
 * {@code OrderService} (docs/adr/0015).
 */
@Service
public class ShipmentService {

    private final ShipmentRepository shipmentRepository;
    private final ShipmentOutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final String shipmentEventsTopic;

    public ShipmentService(
            ShipmentRepository shipmentRepository,
            ShipmentOutboxEventRepository outboxEventRepository,
            ObjectMapper objectMapper,
            @Value("${shipping.kafka.shipment-events-topic:shipment-events}") String shipmentEventsTopic
    ) {
        this.shipmentRepository = shipmentRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.shipmentEventsTopic = shipmentEventsTopic;
    }

    /** A simulated carrier booking — real integration is out of scope, same reasoning as payment-service's gateway stub. */
    @Transactional
    public Shipment createShipment(Long orderId, String customerId) {
        String trackingNumber = "TRACK-" + orderId + "-" + System.nanoTime();
        Shipment shipment = shipmentRepository.save(new Shipment(orderId, customerId, "SimCarrier", trackingNumber));
        ShipmentEvent event = ShipmentEvent.created(orderId, customerId, shipment.getId(), trackingNumber);
        outboxEventRepository.save(new ShipmentOutboxEvent(orderId, "SHIPMENT_CREATED", shipmentEventsTopic, customerId, toJson(event)));
        return shipment;
    }

    /**
     * Records that this order's shipment request ultimately failed (retries
     * exhausted) — no {@code shipments} row is written, since nothing was actually
     * created. This is the business-level signal order-service's Saga reacts to;
     * distinct from the dead-letter-topic publish, which is for ops-level poison
     * message recovery, not saga compensation. See docs/adr/0019.
     */
    @Transactional
    public void recordFailure(Long orderId, String customerId, String reason) {
        ShipmentEvent event = ShipmentEvent.failed(orderId, customerId, reason);
        outboxEventRepository.save(new ShipmentOutboxEvent(orderId, "SHIPMENT_FAILED", shipmentEventsTopic, customerId, toJson(event)));
    }

    /** The compensation primitive the plan's concept checklist asks for — not automatically triggered by this saga's own failure path (see docs/adr/0019), since a failed creation has nothing to cancel. */
    @Transactional
    public Shipment cancel(Long shipmentId) {
        Shipment shipment = shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No shipment with id " + shipmentId));
        shipment.cancel();
        return shipment;
    }

    private String toJson(ShipmentEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize ShipmentEvent for order " + event.orderId(), e);
        }
    }
}
