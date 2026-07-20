package com.shopsphere.orderservice.shipment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.orderservice.client.inventory.InventoryClient;
import com.shopsphere.orderservice.client.payment.PaymentClient;
import com.shopsphere.orderservice.client.payment.PaymentResult;
import com.shopsphere.orderservice.client.pricing.DiscountType;
import com.shopsphere.orderservice.client.pricing.PricingClient;
import com.shopsphere.orderservice.client.pricing.PricingQuoteResponse;
import com.shopsphere.orderservice.order.Order;
import com.shopsphere.orderservice.order.OrderRepository;
import com.shopsphere.orderservice.order.OrderStatus;
import com.shopsphere.orderservice.saga.OrderSagaOrchestrator;
import com.shopsphere.orderservice.saga.dto.CheckoutLineItem;
import com.shopsphere.orderservice.saga.dto.CheckoutRequest;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Proves the real Kafka wiring end to end — not just the orchestrator methods it
 * calls (see {@code OrderSagaOrchestratorTest}), but that {@link OrderShipmentEventListener}
 * actually deserializes a genuine message and routes it correctly. Deliberately
 * <b>not</b> {@code @Transactional}: the order must be genuinely committed before the
 * listener (a separate consumer thread, its own connection) can see it — same
 * reasoning as {@code OrderControllerTest}. Cleans up its own order rows in
 * {@link #cleanUp()} instead.
 *
 * <p>Runs the listener against a throwaway {@code shipment-events-test-*} topic
 * (created/deleted here, same convention as {@code OrderEventPartitioningTest}) rather
 * than the real, long-lived {@code shipment-events} topic — that topic accumulates
 * messages from every other test/live-verification run all day, and a brand-new
 * consumer group reading it from the beginning raced against that growing backlog
 * long enough to make this test either very slow or, worse, occasionally see a
 * different, still-alive test context's consumer (sharing the default group id)
 * claim the message first. A dedicated empty topic per run sidesteps both problems
 * entirely. See docs/adr/0019.
 */
@SpringBootTest
class OrderShipmentEventListenerTest {

    private static final String TEST_TOPIC = "shipment-events-test-" + System.nanoTime();
    private static final String BOOTSTRAP_SERVERS = System.getenv()
            .getOrDefault("KAFKA_BOOTSTRAP_SERVERS", "localhost:29092,localhost:29093,localhost:29094");

    @DynamicPropertySource
    static void useThrowawayShipmentEventsTopic(DynamicPropertyRegistry registry) {
        registry.add("order.kafka.shipment-events-topic", () -> TEST_TOPIC);
        registry.add("spring.kafka.consumer.group-id", () -> "order-service-test-shipment-listener-" + System.nanoTime());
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
    private OrderSagaOrchestrator orchestrator;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private PricingClient pricingClient;

    @MockBean
    private InventoryClient inventoryClient;

    @MockBean
    private PaymentClient paymentClient;

    private Long seededOrderId;

    @AfterEach
    void cleanUp() {
        if (seededOrderId != null) {
            orderRepository.deleteById(seededOrderId);
        }
    }

    @Test
    void createdEventCompletesTheOrder() throws Exception {
        Long orderId = seedOrderAtPaymentCharged("customer-listener-created");

        ShipmentEvent event = new ShipmentEvent(orderId, "customer-listener-created", "CREATED", 555L, "TRACK-555", null);
        kafkaTemplate.send(TEST_TOPIC, "customer-listener-created", objectMapper.writeValueAsString(event))
                .get(10, TimeUnit.SECONDS);

        Order completed = awaitStatus(orderId, OrderStatus.COMPLETED, 20);
        assertThat(completed.getStatus()).isEqualTo(OrderStatus.COMPLETED);
    }

    @Test
    void failedEventCompensatesAndCancelsTheOrder() throws Exception {
        Long orderId = seedOrderAtPaymentCharged("customer-listener-failed");

        ShipmentEvent event = new ShipmentEvent(orderId, "customer-listener-failed", "FAILED", null, null, "carrier permanently unavailable");
        kafkaTemplate.send(TEST_TOPIC, "customer-listener-failed", objectMapper.writeValueAsString(event))
                .get(10, TimeUnit.SECONDS);

        Order cancelled = awaitStatus(orderId, OrderStatus.CANCELLED, 20);
        assertThat(cancelled.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(paymentClient, timeout(20_000)).refund(orderId);
    }

    private Long seedOrderAtPaymentCharged(String customerId) {
        when(pricingClient.quote(any())).thenReturn(
                new PricingQuoteResponse(new BigDecimal("30.00"), BigDecimal.ZERO, new BigDecimal("30.00"), List.of(), new BigDecimal("30.00")));
        when(inventoryClient.decrement(any(), anyInt())).thenReturn(100);
        when(paymentClient.charge(any(), any())).thenReturn(new PaymentResult(true, "test-txn-listener"));

        CheckoutRequest request = new CheckoutRequest(
                customerId,
                List.of(new CheckoutLineItem("SKU-LISTENER-TEST", new BigDecimal("30.00"), 1)),
                DiscountType.NONE, null, List.of(), false);

        Long orderId = orchestrator.checkout(request).orderId();
        seededOrderId = orderId;
        return orderId;
    }

    private Order awaitStatus(Long orderId, OrderStatus expected, int timeoutSeconds) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        Order order;
        do {
            order = orderRepository.findById(orderId).orElseThrow();
            if (order.getStatus() == expected) {
                return order;
            }
            Thread.sleep(300);
        } while (System.currentTimeMillis() < deadline);
        return order;
    }
}
