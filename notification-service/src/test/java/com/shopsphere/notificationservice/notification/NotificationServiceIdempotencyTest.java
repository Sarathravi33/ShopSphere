package com.shopsphere.notificationservice.notification;

import com.shopsphere.notificationservice.kafka.OrderCompletedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Proves the exact scenario docs/adr/0021 exists for: a message redelivered after a
 * crash between processing and acking must not double-send. Calling
 * {@link NotificationService#notifyOrderCompleted} twice with the identical event
 * simulates that redelivery directly — Kafka's own redelivery mechanics (no committed
 * offset because the ack never happened) are what would trigger this in production;
 * calling the method twice reproduces the only part that actually matters here,
 * deterministically, without needing to crash a real consumer process.
 */
@SpringBootTest
class NotificationServiceIdempotencyTest {

    @Autowired
    private NotificationService notificationService;

    @MockBean
    private NotificationSenderClient senderClient;

    @Test
    void redeliveredEventDoesNotSendTwice() {
        long orderId = System.nanoTime();
        OrderCompletedEvent event = new OrderCompletedEvent(
                orderId, "customer-idempotency-test", new BigDecimal("10.00"), false, Instant.now());

        boolean firstAttempt = notificationService.notifyOrderCompleted(event);
        boolean secondAttempt = notificationService.notifyOrderCompleted(event);

        assertThat(firstAttempt).as("the first delivery should actually send").isTrue();
        assertThat(secondAttempt).as("the redelivered duplicate must not send again").isFalse();
        verify(senderClient, times(1)).send(eq("customer-idempotency-test"), any());
    }

    @Test
    void differentOrdersEachSendIndependently() {
        long orderIdA = System.nanoTime();
        long orderIdB = orderIdA + 1;
        OrderCompletedEvent eventA = new OrderCompletedEvent(orderIdA, "customer-a", new BigDecimal("5.00"), false, Instant.now());
        OrderCompletedEvent eventB = new OrderCompletedEvent(orderIdB, "customer-b", new BigDecimal("7.00"), false, Instant.now());

        assertThat(notificationService.notifyOrderCompleted(eventA)).isTrue();
        assertThat(notificationService.notifyOrderCompleted(eventB)).isTrue();

        verify(senderClient, times(1)).send(eq("customer-a"), any());
        verify(senderClient, times(1)).send(eq("customer-b"), any());
    }
}
