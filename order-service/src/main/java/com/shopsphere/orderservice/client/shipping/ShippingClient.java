package com.shopsphere.orderservice.client.shipping;

import org.springframework.stereotype.Component;

/**
 * Stands in for a real shipping/fulfillment service — out of scope for Phase 5, same
 * reasoning as {@link com.shopsphere.orderservice.client.payment.PaymentClient}. Always
 * succeeds: the saga's compensation path is exercised via the payment stub instead, so
 * this one doesn't need its own failure sentinel.
 */
@Component
public class ShippingClient {

    public ShipmentResult createShipment(Long orderId) {
        return new ShipmentResult(true, "stub-shipment-" + orderId);
    }
}
