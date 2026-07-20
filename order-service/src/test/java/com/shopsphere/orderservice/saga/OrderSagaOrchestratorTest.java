package com.shopsphere.orderservice.saga;

import com.shopsphere.orderservice.client.inventory.InsufficientStockException;
import com.shopsphere.orderservice.client.inventory.InventoryClient;
import com.shopsphere.orderservice.client.payment.PaymentClient;
import com.shopsphere.orderservice.client.payment.PaymentGatewayCircuitOpenException;
import com.shopsphere.orderservice.client.payment.PaymentResult;
import com.shopsphere.orderservice.client.pricing.DiscountType;
import com.shopsphere.orderservice.client.pricing.PricingClient;
import com.shopsphere.orderservice.client.pricing.PricingQuoteResponse;
import com.shopsphere.orderservice.fulfillment.FulfillmentDispatchQueue;
import com.shopsphere.orderservice.fulfillment.FulfillmentTicket;
import com.shopsphere.orderservice.order.Order;
import com.shopsphere.orderservice.order.OrderAuditLog;
import com.shopsphere.orderservice.order.OrderAuditLogRepository;
import com.shopsphere.orderservice.order.OrderRepository;
import com.shopsphere.orderservice.order.OrderStatus;
import com.shopsphere.orderservice.outbox.OutboxEvent;
import com.shopsphere.orderservice.outbox.OutboxEventRepository;
import com.shopsphere.orderservice.saga.dto.CheckoutLineItem;
import com.shopsphere.orderservice.saga.dto.CheckoutRequest;
import com.shopsphere.orderservice.saga.dto.CheckoutResult;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Proves the Saga's defining behaviors with real Postgres reads, not just mocked
 * interaction counts: (1) {@link OrderSagaOrchestrator#checkout} drives the order
 * through payment and stops at {@code PAYMENT_CHARGED}, having requested shipment
 * asynchronously (Phase 7 — see docs/adr/0019); (2) a failure before that point
 * compensates every reservation, in the reverse of the order they were made, and
 * leaves the order {@code CANCELLED} with no outbox row; (3)
 * {@link OrderSagaOrchestrator#completeAfterShipmentCreated}/
 * {@link OrderSagaOrchestrator#compensateAfterShipmentFailure} — the Saga's reaction
 * to shipping-service's eventual outcome — correctly finish or compensate (including
 * a real refund call) an order already at {@code PAYMENT_CHARGED}. pricing-service,
 * inventory-service, and payment-service are mocked — this is a unit test of the
 * state machine's own logic; the real Kafka wiring is proven separately by
 * {@code OrderShipmentEventListenerTest}, and the network calls live in
 * Postman/Newman once the service is running.
 */
@SpringBootTest
@Transactional
class OrderSagaOrchestratorTest {

    @Autowired
    private OrderSagaOrchestrator orchestrator;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OrderAuditLogRepository auditLogRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private FulfillmentDispatchQueue fulfillmentDispatchQueue;

    @MockBean
    private PricingClient pricingClient;

    @MockBean
    private InventoryClient inventoryClient;

    @MockBean
    private PaymentClient paymentClient;

    @Test
    void checkoutChargesPaymentAndRequestsShipmentAsynchronously() {
        when(pricingClient.quote(any())).thenReturn(quoteFor("50.00"));
        when(inventoryClient.decrement(any(), anyInt())).thenReturn(100);
        when(paymentClient.charge(any(), any())).thenReturn(new PaymentResult(true, "test-txn-1"));

        CheckoutRequest request = checkoutRequest("customer-1", false);
        CheckoutResult result = orchestrator.checkout(request);

        assertThat(result.status()).isEqualTo(OrderStatus.PAYMENT_CHARGED);
        assertThat(result.total()).isEqualByComparingTo("50.00");

        Order order = orderRepository.findById(result.orderId()).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAYMENT_CHARGED);

        List<OrderAuditLog> auditTrail = auditLogRepository.findByOrderIdOrderByCreatedAtAsc(result.orderId());
        assertThat(auditTrail).extracting(OrderAuditLog::getEventType).containsExactly(
                "ORDER_CREATED", "INVENTORY_RESERVED", "PAYMENT_CHARGED", "SHIPMENT_REQUESTED");

        List<OutboxEvent> outboxEvents = outboxEventRepository.findUnprocessed();
        Optional<OutboxEvent> event = outboxEvents.stream()
                .filter(e -> e.getAggregateId().equals(result.orderId()))
                .findFirst();
        assertThat(event).isPresent();
        assertThat(event.get().getEventType()).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(event.get().getTopic()).isEqualTo("shipment-requests");
        assertThat(event.get().getPartitionKey()).isEqualTo("customer-1");

        assertThat(fulfillmentDispatchQueue.pollNext())
                .as("fulfillment dispatch only happens once shipment is actually created (async), not at checkout time")
                .isEmpty();
    }

    @Test
    void completingAfterShipmentCreatedFinishesTheOrderAndEnqueuesDispatch() {
        when(pricingClient.quote(any())).thenReturn(quoteFor("50.00"));
        when(inventoryClient.decrement(any(), anyInt())).thenReturn(100);
        when(paymentClient.charge(any(), any())).thenReturn(new PaymentResult(true, "test-txn-2"));

        CheckoutRequest request = checkoutRequest("customer-5", true);
        Long orderId = orchestrator.checkout(request).orderId();

        orchestrator.completeAfterShipmentCreated(orderId, 999L, "TRACK-999");

        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.COMPLETED);

        List<OrderAuditLog> auditTrail = auditLogRepository.findByOrderIdOrderByCreatedAtAsc(orderId);
        assertThat(auditTrail).extracting(OrderAuditLog::getEventType).containsExactly(
                "ORDER_CREATED", "INVENTORY_RESERVED", "PAYMENT_CHARGED", "SHIPMENT_REQUESTED",
                "SHIPMENT_CREATED", "ORDER_COMPLETED");

        Optional<OutboxEvent> completedEvent = outboxEventRepository.findUnprocessed().stream()
                .filter(e -> e.getAggregateId().equals(orderId) && e.getEventType().equals("ORDER_COMPLETED"))
                .findFirst();
        assertThat(completedEvent).isPresent();
        assertThat(completedEvent.get().getTopic()).isEqualTo("order-events");

        Optional<FulfillmentTicket> ticket = fulfillmentDispatchQueue.pollNext();
        assertThat(ticket).isPresent();
        assertThat(ticket.get().orderId()).isEqualTo(orderId);
        assertThat(ticket.get().expedited()).isTrue();
    }

    @Test
    void compensatingAfterShipmentFailureReleasesInventoryRefundsPaymentAndCancels() {
        when(pricingClient.quote(any())).thenReturn(quoteFor("50.00"));
        when(inventoryClient.decrement(any(), anyInt())).thenReturn(100);
        when(paymentClient.charge(any(), any())).thenReturn(new PaymentResult(true, "test-txn-3"));

        CheckoutRequest request = checkoutRequest("customer-6", false);
        Long orderId = orchestrator.checkout(request).orderId();

        orchestrator.compensateAfterShipmentFailure(orderId, "carrier outage");

        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);

        InOrder callOrder = inOrder(inventoryClient);
        callOrder.verify(inventoryClient).decrement("SKU-SAGA-1", 1);
        callOrder.verify(inventoryClient).decrement("SKU-SAGA-2", 2);
        callOrder.verify(inventoryClient).release("SKU-SAGA-2", 2);
        callOrder.verify(inventoryClient).release("SKU-SAGA-1", 1);
        verify(paymentClient).refund(orderId);

        List<OrderAuditLog> auditTrail = auditLogRepository.findByOrderIdOrderByCreatedAtAsc(orderId);
        assertThat(auditTrail).extracting(OrderAuditLog::getEventType).containsExactly(
                "ORDER_CREATED", "INVENTORY_RESERVED", "PAYMENT_CHARGED", "SHIPMENT_REQUESTED",
                "PAYMENT_REFUNDED", "ORDER_CANCELLED");

        assertThat(fulfillmentDispatchQueue.pollNext()).isEmpty();
    }

    @Test
    void refundFailureDuringShipmentCompensationDoesNotBlockCancellation() {
        when(pricingClient.quote(any())).thenReturn(quoteFor("50.00"));
        when(inventoryClient.decrement(any(), anyInt())).thenReturn(100);
        when(paymentClient.charge(any(), any())).thenReturn(new PaymentResult(true, "test-txn-4"));
        doThrow(new RuntimeException("payment-service unreachable")).when(paymentClient).refund(any());

        CheckoutRequest request = checkoutRequest("customer-7", false);
        Long orderId = orchestrator.checkout(request).orderId();

        orchestrator.compensateAfterShipmentFailure(orderId, "carrier outage");

        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getStatus())
                .as("a refund failure must not stop the order from still being cancelled")
                .isEqualTo(OrderStatus.CANCELLED);

        List<OrderAuditLog> auditTrail = auditLogRepository.findByOrderIdOrderByCreatedAtAsc(orderId);
        assertThat(auditTrail).extracting(OrderAuditLog::getEventType)
                .contains("COMPENSATION_FAILED", "ORDER_CANCELLED");
    }

    @Test
    void paymentDeclineCompensatesReservationsInReverseOrderAndCancelsOrder() {
        when(pricingClient.quote(any())).thenReturn(quoteFor("100000.00"));
        when(inventoryClient.decrement(any(), anyInt())).thenReturn(100);
        when(paymentClient.charge(any(), any())).thenReturn(new PaymentResult(false, null));

        CheckoutRequest request = checkoutRequest("customer-2", false);

        SagaFailedException failure = assertThrows(SagaFailedException.class, () -> orchestrator.checkout(request));
        assertThat(failure.getMessage()).contains("payment declined");

        InOrder callOrder = inOrder(inventoryClient);
        callOrder.verify(inventoryClient).decrement("SKU-SAGA-1", 1);
        callOrder.verify(inventoryClient).decrement("SKU-SAGA-2", 2);
        // Compensation releases in the reverse of the reservation order.
        callOrder.verify(inventoryClient).release("SKU-SAGA-2", 2);
        callOrder.verify(inventoryClient).release("SKU-SAGA-1", 1);

        List<Order> allOrders = orderRepository.findAll();
        Order order = allOrders.stream()
                .filter(o -> o.getCustomerId().equals("customer-2"))
                .findFirst().orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);

        List<OrderAuditLog> auditTrail = auditLogRepository.findByOrderIdOrderByCreatedAtAsc(order.getId());
        assertThat(auditTrail).extracting(OrderAuditLog::getEventType)
                .containsSubsequence("ORDER_CREATED", "INVENTORY_RESERVED", "ORDER_CANCELLED");
        assertThat(auditTrail).noneMatch(log -> log.getEventType().equals("COMPENSATION_FAILED"));

        boolean hasOutboxEvent = outboxEventRepository.findUnprocessed().stream()
                .anyMatch(e -> e.getAggregateId().equals(order.getId()));
        assertThat(hasOutboxEvent).isFalse();

        assertThat(fulfillmentDispatchQueue.pollNext())
                .as("a cancelled order must never reach the fulfillment dispatch queue")
                .isEmpty();
    }

    @Test
    void reservationFailureOnSecondItemOnlyReleasesTheFirst() {
        when(pricingClient.quote(any())).thenReturn(quoteFor("50.00"));
        when(inventoryClient.decrement(eq("SKU-SAGA-1"), anyInt())).thenReturn(100);
        doThrow(new InsufficientStockException("SKU-SAGA-2"))
                .when(inventoryClient).decrement(eq("SKU-SAGA-2"), anyInt());

        CheckoutRequest request = checkoutRequest("customer-3", false);

        assertThrows(SagaFailedException.class, () -> orchestrator.checkout(request));

        verify(inventoryClient).release("SKU-SAGA-1", 1);
        verify(inventoryClient, never()).release(eq("SKU-SAGA-2"), anyInt());
    }

    @Test
    void paymentServiceInfrastructureFailureCompensatesJustLikeADecline() {
        when(pricingClient.quote(any())).thenReturn(quoteFor("50.00"));
        when(inventoryClient.decrement(any(), anyInt())).thenReturn(100);
        when(paymentClient.charge(any(), any())).thenThrow(new PaymentGatewayCircuitOpenException());

        CheckoutRequest request = checkoutRequest("customer-4", false);

        SagaFailedException failure = assertThrows(SagaFailedException.class, () -> orchestrator.checkout(request));
        assertThat(failure.getMessage()).contains("payment call failed");

        verify(inventoryClient).release("SKU-SAGA-2", 2);
        verify(inventoryClient).release("SKU-SAGA-1", 1);

        Order order = orderRepository.findAll().stream()
                .filter(o -> o.getCustomerId().equals("customer-4"))
                .findFirst().orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    private static PricingQuoteResponse quoteFor(String total) {
        return new PricingQuoteResponse(new BigDecimal(total), BigDecimal.ZERO, new BigDecimal(total), List.of(), new BigDecimal(total));
    }

    private static CheckoutRequest checkoutRequest(String customerId, boolean expedited) {
        return new CheckoutRequest(
                customerId,
                List.of(
                        new CheckoutLineItem("SKU-SAGA-1", new BigDecimal("10.00"), 1),
                        new CheckoutLineItem("SKU-SAGA-2", new BigDecimal("20.00"), 2)
                ),
                DiscountType.NONE,
                null,
                List.of(),
                expedited
        );
    }
}
