package com.shopsphere.orderservice.fulfillment;

import java.time.Instant;

/** One completed order awaiting fulfillment dispatch — ordering is {@link FulfillmentDispatchQueue}'s concern, not this record's. */
public record FulfillmentTicket(Long orderId, String customerId, boolean expedited, Instant enqueuedAt) {
}
