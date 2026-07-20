package com.shopsphere.orderservice.saga;

import com.shopsphere.orderservice.client.inventory.InventoryClient;
import com.shopsphere.orderservice.client.payment.PaymentClient;
import com.shopsphere.orderservice.client.payment.PaymentResult;
import com.shopsphere.orderservice.client.pricing.PricingClient;
import com.shopsphere.orderservice.client.pricing.PricingLineItem;
import com.shopsphere.orderservice.client.pricing.PricingQuoteRequest;
import com.shopsphere.orderservice.client.pricing.PricingQuoteResponse;
import com.shopsphere.orderservice.client.shipping.ShipmentResult;
import com.shopsphere.orderservice.client.shipping.ShippingClient;
import com.shopsphere.orderservice.fulfillment.FulfillmentDispatchQueue;
import com.shopsphere.orderservice.fulfillment.FulfillmentTicket;
import com.shopsphere.orderservice.order.Order;
import com.shopsphere.orderservice.order.OrderAuditService;
import com.shopsphere.orderservice.order.OrderItem;
import com.shopsphere.orderservice.order.OrderService;
import com.shopsphere.orderservice.order.OrderStatus;
import com.shopsphere.orderservice.outbox.OrderCompletedEvent;
import com.shopsphere.orderservice.saga.dto.CheckoutLineItem;
import com.shopsphere.orderservice.saga.dto.CheckoutRequest;
import com.shopsphere.orderservice.saga.dto.CheckoutResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * <p>No step here spans a distributed transaction: each remote call (pricing,
 * inventory, payment, shipping) is a plain synchronous HTTP call, and every local state
 * transition is its own short {@code @Transactional} write in {@link OrderService}.
 * Failure past the point the order row exists triggers compensation — releasing
 * whatever inventory was already reserved, in reverse order — rather than leaving a
 * half-applied order.
 */
@Component
public class OrderSagaOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaOrchestrator.class);

    private final PricingClient pricingClient;
    private final InventoryClient inventoryClient;
    private final PaymentClient paymentClient;
    private final ShippingClient shippingClient;
    private final OrderService orderService;
    private final OrderAuditService auditService;
    private final FulfillmentDispatchQueue fulfillmentDispatchQueue;

    public OrderSagaOrchestrator(
            PricingClient pricingClient,
            InventoryClient inventoryClient,
            PaymentClient paymentClient,
            ShippingClient shippingClient,
            OrderService orderService,
            OrderAuditService auditService,
            FulfillmentDispatchQueue fulfillmentDispatchQueue
    ) {
        this.pricingClient = pricingClient;
        this.inventoryClient = inventoryClient;
        this.paymentClient = paymentClient;
        this.shippingClient = shippingClient;
        this.orderService = orderService;
        this.auditService = auditService;
        this.fulfillmentDispatchQueue = fulfillmentDispatchQueue;
    }

    /**
     * Runs the checkout Saga to completion, or throws {@link SagaFailedException} after
     * fully compensating whatever had already succeeded.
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
        orderService.updateStatus(orderId, OrderStatus.PAYMENT_CHARGED);
        auditService.record(orderId, "PAYMENT_CHARGED", "transactionId=" + payment.transactionId());

        ShipmentResult shipment = shippingClient.createShipment(orderId);
        if (!shipment.created()) {
            failAndCompensate(orderId, request.items(), "shipment creation failed");
        }
        orderService.updateStatus(orderId, OrderStatus.SHIPMENT_CREATED);
        auditService.record(orderId, "SHIPMENT_CREATED", "shipmentId=" + shipment.shipmentId());

        orderService.completeOrder(orderId, new OrderCompletedEvent(
                orderId, request.customerId(), quote.total(), request.expedited(), Instant.now()));
        auditService.record(orderId, "ORDER_COMPLETED", "shipmentId=" + shipment.shipmentId());

        fulfillmentDispatchQueue.enqueue(new FulfillmentTicket(orderId, request.customerId(), request.expedited(), Instant.now()));

        return new CheckoutResult(orderId, OrderStatus.COMPLETED, quote.total());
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
        List<CheckoutLineItem> reserved = new ArrayList<>();
        try {
            for (CheckoutLineItem item : items) {
                inventoryClient.decrement(item.sku(), item.quantity());
                reserved.add(item);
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
     * already fully reserved (payment decline, shipment failure) — every line item was
     * reserved by this point, so every one gets released. Always throws.
     */
    private void failAndCompensate(Long orderId, List<CheckoutLineItem> allItems, String reason) {
        orderService.updateStatus(orderId, OrderStatus.COMPENSATING);
        releaseInReverseOrder(orderId, allItems);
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
    private void releaseInReverseOrder(Long orderId, List<CheckoutLineItem> reservedItems) {
        List<CheckoutLineItem> reversed = new ArrayList<>(reservedItems);
        Collections.reverse(reversed);
        for (CheckoutLineItem item : reversed) {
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
}
