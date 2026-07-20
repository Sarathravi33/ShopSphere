package com.shopsphere.orderservice.saga;

import com.shopsphere.orderservice.client.inventory.InventoryClient;
import com.shopsphere.orderservice.client.payment.PaymentClient;
import com.shopsphere.orderservice.client.payment.PaymentResult;
import com.shopsphere.orderservice.client.pricing.PricingClient;
import com.shopsphere.orderservice.client.pricing.PricingLineItem;
import com.shopsphere.orderservice.client.pricing.PricingQuoteRequest;
import com.shopsphere.orderservice.client.pricing.PricingQuoteResponse;
import com.shopsphere.orderservice.fulfillment.FulfillmentDispatchQueue;
import com.shopsphere.orderservice.fulfillment.FulfillmentTicket;
import com.shopsphere.orderservice.order.Order;
import com.shopsphere.orderservice.order.OrderAuditService;
import com.shopsphere.orderservice.order.OrderItem;
import com.shopsphere.orderservice.order.OrderService;
import com.shopsphere.orderservice.order.OrderStatus;
import com.shopsphere.orderservice.outbox.OrderCompletedEvent;
import com.shopsphere.orderservice.outbox.ShipmentRequestedEvent;
import com.shopsphere.orderservice.saga.dto.CheckoutLineItem;
import com.shopsphere.orderservice.saga.dto.CheckoutRequest;
import com.shopsphere.orderservice.saga.dto.CheckoutResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The checkout Saga, written out as an explicit state machine rather than reached for a
 * saga framework (Axon, Camunda, etc.) — every transition and every compensating action
 * below is code you can read top to bottom. See docs/adr/0014-saga-orchestration.md for
 * why.
 *
 * <p>No step here spans a distributed transaction: pricing/inventory/payment are plain
 * synchronous HTTP calls, and every local state transition is its own short
 * {@code @Transactional} write in {@link OrderService}. Shipment creation (Phase 7) is
 * the one asynchronous step — {@link #checkout} requests it via a Kafka event and
 * returns once payment is charged; {@link #completeAfterShipmentCreated} and
 * {@link #compensateAfterShipmentFailure} react later, from
 * {@code OrderShipmentEventListener}, to shipping-service's eventual outcome. See
 * docs/adr/0019-async-shipment-step-and-kafka-listener-error-handling.md.
 */
@Component
public class OrderSagaOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaOrchestrator.class);

    private final PricingClient pricingClient;
    private final InventoryClient inventoryClient;
    private final PaymentClient paymentClient;
    private final OrderService orderService;
    private final OrderAuditService auditService;
    private final FulfillmentDispatchQueue fulfillmentDispatchQueue;
    private final String orderEventsTopic;
    private final String shipmentRequestsTopic;

    public OrderSagaOrchestrator(
            PricingClient pricingClient,
            InventoryClient inventoryClient,
            PaymentClient paymentClient,
            OrderService orderService,
            OrderAuditService auditService,
            FulfillmentDispatchQueue fulfillmentDispatchQueue,
            @Value("${order.kafka.order-events-topic:order-events}") String orderEventsTopic,
            @Value("${order.kafka.shipment-requests-topic:shipment-requests}") String shipmentRequestsTopic
    ) {
        this.pricingClient = pricingClient;
        this.inventoryClient = inventoryClient;
        this.paymentClient = paymentClient;
        this.orderService = orderService;
        this.auditService = auditService;
        this.fulfillmentDispatchQueue = fulfillmentDispatchQueue;
        this.orderEventsTopic = orderEventsTopic;
        this.shipmentRequestsTopic = shipmentRequestsTopic;
    }

    /**
     * Runs the checkout Saga through payment, then requests shipment asynchronously
     * and returns — the caller sees {@code PAYMENT_CHARGED}, not {@code COMPLETED};
     * completion (or compensation) happens later, out-of-band, reacting to
     * shipping-service's {@code shipment-events}. Throws {@link SagaFailedException}
     * if pricing/inventory/payment fail and everything so far has been compensated.
     */
    public CheckoutResult checkout(CheckoutRequest request) {
        PricingQuoteResponse quote = quote(request);

        Order order = orderService.createOrder(
                request.customerId(), toOrderItems(request.items()), quote.total(), request.expedited());
        Long orderId = order.getId();
        auditService.record(orderId, "ORDER_CREATED", "total=" + quote.total() + " items=" + request.items().size());

        reserveInventory(orderId, request.items());
        orderService.updateStatus(orderId, OrderStatus.INVENTORY_RESERVED);
        auditService.record(orderId, "INVENTORY_RESERVED", "items=" + request.items().size());

        PaymentResult payment;
        try {
            payment = paymentClient.charge(orderId, quote.total());
        } catch (RuntimeException paymentCallFailure) {
            // Covers payment-service being over capacity (429), its gateway circuit
            // being open (503), or a single gateway call failing (502) — none of these
            // are a business decline, but all mean this order cannot proceed right now.
            failAndCompensate(orderId, request.items(), "payment call failed: " + paymentCallFailure.getMessage());
            throw paymentCallFailure;
        }
        if (!payment.approved()) {
            failAndCompensate(orderId, request.items(), "payment declined for amount " + quote.total());
        }
        auditService.record(orderId, "PAYMENT_CHARGED", "transactionId=" + payment.transactionId());

        orderService.requestShipment(orderId, new ShipmentRequestedEvent(orderId, request.customerId(), Instant.now()), shipmentRequestsTopic);
        auditService.record(orderId, "SHIPMENT_REQUESTED", "topic=" + shipmentRequestsTopic);

        return new CheckoutResult(orderId, OrderStatus.PAYMENT_CHARGED, quote.total());
    }

    /**
     * Reacts to shipping-service reporting a shipment was created — completes the
     * order and enqueues fulfillment dispatch. Called by
     * {@code OrderShipmentEventListener}, not from {@link #checkout} directly, since
     * shipment creation happens out-of-band via Kafka.
     */
    public void completeAfterShipmentCreated(Long orderId, Long shipmentId, String trackingNumber) {
        Order order = orderService.getWithItems(orderId);
        orderService.updateStatus(orderId, OrderStatus.SHIPMENT_CREATED);
        auditService.record(orderId, "SHIPMENT_CREATED", "shipmentId=" + shipmentId + " trackingNumber=" + trackingNumber);

        orderService.completeOrder(orderId, new OrderCompletedEvent(
                orderId, order.getCustomerId(), order.getTotalAmount(), order.isExpedited(), Instant.now()), orderEventsTopic);
        auditService.record(orderId, "ORDER_COMPLETED", "shipmentId=" + shipmentId);

        fulfillmentDispatchQueue.enqueue(new FulfillmentTicket(orderId, order.getCustomerId(), order.isExpedited(), Instant.now()));
    }

    /**
     * Reacts to shipping-service reporting a shipment request ultimately failed
     * (retries exhausted) — compensates everything done so far: releases every
     * reserved line item's inventory, in reverse order, and refunds the payment
     * (which, unlike inventory reservation, had already fully succeeded by this
     * point). Called by {@code OrderShipmentEventListener}.
     */
    public void compensateAfterShipmentFailure(Long orderId, String reason) {
        Order order = orderService.getWithItems(orderId);
        orderService.updateStatus(orderId, OrderStatus.COMPENSATING);

        releaseInReverseOrder(orderId, order.getItems().stream()
                .map(item -> new ReservedLine(item.getProductId(), item.getQuantity()))
                .toList());

        try {
            paymentClient.refund(orderId);
            auditService.record(orderId, "PAYMENT_REFUNDED", "reason=shipment creation failed");
        } catch (RuntimeException refundFailure) {
            log.error("Compensation failed to refund payment for order {} — manual reconciliation needed", orderId, refundFailure);
            auditService.record(orderId, "COMPENSATION_FAILED", "payment refund failed: " + refundFailure.getMessage());
        }

        auditService.record(orderId, "ORDER_CANCELLED", "shipment creation failed: " + reason);
        orderService.updateStatus(orderId, OrderStatus.CANCELLED);
    }

    private PricingQuoteResponse quote(CheckoutRequest request) {
        List<PricingLineItem> lineItems = request.items().stream()
                .map(item -> new PricingLineItem(item.sku(), item.unitPrice(), item.quantity()))
                .toList();
        return pricingClient.quote(new PricingQuoteRequest(lineItems, request.discountType(), request.discountValue(), request.addOns()));
    }

    /**
     * Reserves every line item in order, tracking successes as it goes. A failure
     * partway through triggers compensation for exactly the lines already reserved —
     * not the whole request, since the failed line and anything after it were never
     * applied.
     */
    private void reserveInventory(Long orderId, List<CheckoutLineItem> items) {
        List<ReservedLine> reserved = new ArrayList<>();
        try {
            for (CheckoutLineItem item : items) {
                inventoryClient.decrement(item.sku(), item.quantity());
                reserved.add(new ReservedLine(item.sku(), item.quantity()));
            }
        } catch (RuntimeException reservationFailure) {
            orderService.updateStatus(orderId, OrderStatus.COMPENSATING);
            releaseInReverseOrder(orderId, reserved);
            auditService.record(orderId, "ORDER_CANCELLED", "inventory reservation failed: " + reservationFailure.getMessage());
            orderService.updateStatus(orderId, OrderStatus.CANCELLED);
            throw new SagaFailedException("inventory reservation failed for order " + orderId, reservationFailure);
        }
    }

    /**
     * Compensation entry point for failures discovered <em>after</em> inventory was
     * already fully reserved (payment decline/failure) — every line item was reserved
     * by this point, so every one gets released. Always throws.
     */
    private void failAndCompensate(Long orderId, List<CheckoutLineItem> allItems, String reason) {
        orderService.updateStatus(orderId, OrderStatus.COMPENSATING);
        releaseInReverseOrder(orderId, allItems.stream().map(item -> new ReservedLine(item.sku(), item.quantity())).toList());
        auditService.record(orderId, "ORDER_CANCELLED", reason);
        orderService.updateStatus(orderId, OrderStatus.CANCELLED);
        throw new SagaFailedException("checkout saga failed for order " + orderId + ": " + reason);
    }

    /**
     * Undoes reservations in the reverse of the order they were made — the standard
     * compensating-transaction rule. A release failure is logged and audited, not
     * rethrown: one bad release must not stop the rest of the rollback, and the
     * resulting oversell risk is surfaced for manual reconciliation rather than hidden.
     */
    private void releaseInReverseOrder(Long orderId, List<ReservedLine> reservedItems) {
        List<ReservedLine> reversed = new ArrayList<>(reservedItems);
        Collections.reverse(reversed);
        for (ReservedLine item : reversed) {
            try {
                inventoryClient.release(item.sku(), item.quantity());
            } catch (RuntimeException releaseFailure) {
                log.error("Compensation failed to release {} units of sku {} for order {} — manual reconciliation needed",
                        item.quantity(), item.sku(), orderId, releaseFailure);
                auditService.record(orderId, "COMPENSATION_FAILED",
                        "sku=" + item.sku() + " quantity=" + item.quantity() + " error=" + releaseFailure.getMessage());
            }
        }
    }

    private List<OrderItem> toOrderItems(List<CheckoutLineItem> items) {
        return items.stream()
                .map(item -> new OrderItem(item.sku(), item.quantity(), item.unitPrice()))
                .toList();
    }

    /** A sku+quantity pair to release — decouples {@link #releaseInReverseOrder} from any one caller's DTO shape (a request's {@link CheckoutLineItem} or a persisted {@link OrderItem}). */
    private record ReservedLine(String sku, int quantity) {
    }
}
