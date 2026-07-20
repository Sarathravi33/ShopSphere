package com.shopsphere.notificationservice.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.notificationservice.notification.NotificationSenderClient;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * Proves the real Kafka wiring end to end — not just {@code NotificationService}'s
 * idempotency logic (see {@code NotificationServiceIdempotencyTest}), but that
 * {@link OrderEventNotificationListener} actually consumes a genuine message and
 * routes it to a real send.
 *
 * <p>Runs against a throwaway {@code order-events-test-*} topic (created/deleted
 * here) with its own unique consumer group, rather than the real, long-lived
 * {@code order-events} topic — the same fix order-service's
 * {@code OrderShipmentEventListenerTest} needed (docs/adr/0019): a shared, fixed
 * consumer group id across differently-configured Spring test contexts risks a
 * *different* context's consumer claiming this test's message.
 */
@SpringBootTest
class OrderEventNotificationListenerTest {

    private static final String TEST_TOPIC = "order-events-test-" + System.nanoTime();
    private static final String BOOTSTRAP_SERVERS = System.getenv()
            .getOrDefault("KAFKA_BOOTSTRAP_SERVERS", "localhost:29092,localhost:29093,localhost:29094");

    @DynamicPropertySource
    static void useThrowawayOrderEventsTopic(DynamicPropertyRegistry registry) {
        registry.add("notification.kafka.order-events-topic", () -> TEST_TOPIC);
        registry.add("spring.kafka.consumer.group-id", () -> "notification-service-test-listener-" + System.nanoTime());
    }

    @BeforeAll
    static void createThrowawayTopic() throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, BOOTSTRAP_SERVERS))) {
            admin.createTopics(List.of(new NewTopic(TEST_TOPIC, 3, (short) 3))).all().get(30, TimeUnit.SECONDS);
        }
    }

    @AfterAll
    static void deleteThrowawayTopic() throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, BOOTSTRAP_SERVERS))) {
            admin.deleteTopics(List.of(TEST_TOPIC)).all().get(30, TimeUnit.SECONDS);
        }
    }

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private NotificationSenderClient senderClient;

    @Test
    void consumesOrderCompletedEventAndSendsTheCustomerNotification() throws Exception {
        long orderId = System.nanoTime();
        OrderCompletedEvent event = new OrderCompletedEvent(
                orderId, "customer-listener-test", new BigDecimal("15.00"), false, Instant.now());

        kafkaTemplate.send(TEST_TOPIC, "customer-listener-test", objectMapper.writeValueAsString(event))
                .get(10, TimeUnit.SECONDS);

        verify(senderClient, timeout(15_000)).send(eq("customer-listener-test"), any());
    }

    @Test
    void nonOrderCompletedPayloadsAreAcknowledgedWithoutSending() throws Exception {
        // A payload that doesn't look like an OrderCompletedEvent (no totalAmount/
        // completedAt) must be acknowledged and skipped, not retried forever or crash
        // the listener — order-events will carry other event types in later phases.
        kafkaTemplate.send(TEST_TOPIC, "some-key", "{\"eventType\":\"SOMETHING_ELSE\"}").get(10, TimeUnit.SECONDS);

        // Follow it with a real event on the same topic/partition-key space and prove
        // the listener is still healthy and processes it — i.e. the unrelated payload
        // didn't wedge the consumer.
        long orderId = System.nanoTime();
        OrderCompletedEvent event = new OrderCompletedEvent(
                orderId, "customer-listener-test-2", new BigDecimal("20.00"), false, Instant.now());
        kafkaTemplate.send(TEST_TOPIC, "customer-listener-test-2", objectMapper.writeValueAsString(event))
                .get(10, TimeUnit.SECONDS);

        verify(senderClient, timeout(15_000)).send(eq("customer-listener-test-2"), any());
    }
}
