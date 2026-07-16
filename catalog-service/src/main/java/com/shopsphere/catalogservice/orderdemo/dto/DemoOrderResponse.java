package com.shopsphere.catalogservice.orderdemo.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

/** Response shape for the demo-order lookup endpoint — see the containing package's package-info. */
@Schema(description = "A demo order with its line items (N+1 exercise harness, not the real order API)")
public record DemoOrderResponse(Long id, String customerId, List<Item> items) {

    /** One line item, denormalized with the product's display name for convenience. */
    public record Item(Long productId, String productName, int quantity, BigDecimal priceAtPurchase) {
    }
}
