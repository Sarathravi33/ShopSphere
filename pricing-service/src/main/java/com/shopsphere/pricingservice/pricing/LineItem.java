package com.shopsphere.pricingservice.pricing;

import java.math.BigDecimal;

/**
 * One line of a cart being quoted — just enough for the discount strategies to work
 * with (unit price and quantity, not the full catalog/inventory picture). This
 * service doesn't own or fetch product data; whatever calls it (eventually
 * order-service, Phase 5) supplies these values already resolved.
 */
public record LineItem(String productId, BigDecimal unitPrice, int quantity) {

    public BigDecimal lineTotal() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }
}
