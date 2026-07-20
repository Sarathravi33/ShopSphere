package com.shopsphere.notificationservice.notification;

import java.time.Instant;

/** One notification that was actually sent (not one that was skipped as a duplicate). */
public record SentNotification(Long orderId, String customerId, String channel, Instant sentAt) {
}
