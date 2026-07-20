package com.shopsphere.orderservice.order;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.orderservice.outbox.OrderCompletedEvent;
import com.shopsphere.orderservice.outbox.OutboxEvent;
import com.shopsphere.orderservice.outbox.OutboxEventRepository;
import com.shopsphere.orderservice.outbox.ShipmentRequestedEvent;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

/**
 * The Saga's local-transaction boundary — every method here is a short, self-contained
 * {@code @Transactional} write. {@link com.shopsphere.orderservice.saga.OrderSagaOrchestrator}
 * calls these between remote calls to inventory-service, pricing-service, and the
 * payment/shipping stubs; none of those remote calls ever happen inside one of these
 * transactions, because a saga step is deliberately never a distributed transaction —
 * see docs/adr/0014-saga-orchestration.md.
 */
@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    public OrderService(OrderRepository orderRepository, OutboxEventRepository outboxEventRepository, ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public Order createOrder(String customerId, List<OrderItem> items, BigDecimal totalAmount, boolean expedited) {
        Order order = new Order(customerId, totalAmount, expedited);
        items.forEach(order::addItem);
        return orderRepository.save(order);
    }

    @Transactional
    public void updateStatus(Long orderId, OrderStatus status) {
        getOrThrow(orderId).setStatus(status);
    }

    /**
     * The payment-charged transition: sets {@code PAYMENT_CHARGED} and writes a
     * {@code SHIPMENT_REQUESTED} outbox row in the same local transaction — shipment
     * creation is Phase 7's async saga step (see {@code ShipmentRequestListener} in
     * shipping-service), not a synchronous call, so requesting it is itself just
     * another outbox-published event, atomic with the status change exactly like
     * {@link #completeOrder}.
     */
    @Transactional
    public void requestShipment(Long orderId, ShipmentRequestedEvent event, String topic) {
        Order order = getOrThrow(orderId);
        order.setStatus(OrderStatus.PAYMENT_CHARGED);
        outboxEventRepository.save(new OutboxEvent(orderId, "SHIPMENT_REQUESTED", topic, event.customerId(), toJson(event)));
    }

    /**
     * Terminal success transition: sets {@code COMPLETED} and writes the outbox row in
     * the same local transaction as that status change — see {@link OutboxEvent}'s
     * Javadoc for why that atomicity is the entire point of the pattern.
     */
    @Transactional
    public void completeOrder(Long orderId, OrderCompletedEvent event, String topic) {
        Order order = getOrThrow(orderId);
        order.setStatus(OrderStatus.COMPLETED);
        outboxEventRepository.save(new OutboxEvent(orderId, "ORDER_COMPLETED", topic, event.customerId(), toJson(event)));
    }

    /**
     * Loads an order with its items fetch-joined — for reads that need
     * {@code items} (the async shipment-event listener re-deriving compensation/
     * completion details it no longer has in memory). Uses
     * {@link OrderRepository#findWithItemsById} for the same reason
     * {@code OrderController.getById} does — see docs/adr/0007.
     */
    public Order getWithItems(Long orderId) {
        return orderRepository.findWithItemsById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No order with id " + orderId));
    }

    private Order getOrThrow(Long orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No order with id " + orderId));
    }

    private String toJson(Object event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize outbox event payload for " + event, e);
        }
    }
}
