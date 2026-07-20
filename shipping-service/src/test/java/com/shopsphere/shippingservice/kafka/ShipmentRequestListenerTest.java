package com.shopsphere.shippingservice.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.shippingservice.shipment.Shipment;
import com.shopsphere.shippingservice.shipment.ShipmentRepository;
import com.shopsphere.shippingservice.shipment.ShipmentStatus;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves {@link ShipmentRequestListener}'s two real behaviors against the live
 * 3-broker Kafka cluster and the actual {@code shipment-requests}/{@code
 * shipment-events}/{@code shipment-requests.DLT} topics — not a mocked container:
 * (1) a normal request creates a {@code Shipment} and emits a {@code CREATED} event;
 * (2) the {@link SimulatedCarrierException} sentinel exhausts the configured retries,
 * lands on the dead-letter-topic, AND emits a business-level {@code FAILED} event —
 * proving the DLT publish alone is not what drives saga compensation (see
 * docs/adr/0019). Each test uses a fresh, effectively-unique {@code orderId} so it can
 * pick its own message out of whatever this long-lived topic already holds.
 */
@SpringBootTest
class ShipmentRequestListenerTest {

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ShipmentRepository shipmentRepository;

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    @Test
    void successfulShipmentRequestCreatesShipmentAndEmitsCreatedEvent() throws Exception {
        long orderId = uniqueOrderId();
        String customerId = "customer-ship-success-" + orderId;
        sendShipmentRequest(orderId, customerId);

        Optional<String> createdEvent = pollForMatch("shipment-events", "success",
                json -> json.contains("\"orderId\":" + orderId) && json.contains("\"status\":\"CREATED\""),
                Duration.ofSeconds(15));
        assertThat(createdEvent).as("a CREATED event should be emitted for a normal request").isPresent();

        List<Shipment> shipments = shipmentRepository.findByOrderId(orderId);
        assertThat(shipments).hasSize(1);
        assertThat(shipments.get(0).getStatus()).isEqualTo(ShipmentStatus.CREATED);
    }

    @Test
    void exhaustedRetriesLandOnDeadLetterTopicAndEmitAFailedEvent() throws Exception {
        long orderId = uniqueOrderId();
        String customerId = "customer-ship-fail-" + orderId + "-" + ShipmentRequestListener.SIMULATE_FAILURE_MARKER;
        sendShipmentRequest(orderId, customerId);

        Optional<String> dltMessage = pollForMatch("shipment-requests.DLT", "dlt",
                json -> json.contains("\"orderId\":" + orderId), Duration.ofSeconds(20));
        assertThat(dltMessage)
                .as("the poison message should land on the dead-letter-topic once retries are exhausted")
                .isPresent();

        Optional<String> failedEvent = pollForMatch("shipment-events", "failed",
                json -> json.contains("\"orderId\":" + orderId) && json.contains("\"status\":\"FAILED\""),
                Duration.ofSeconds(10));
        assertThat(failedEvent)
                .as("a business-level SHIPMENT_FAILED event must be emitted — the DLT publish alone doesn't reach order-service")
                .isPresent();
        assertThat(failedEvent.get()).contains("Simulated carrier outage");

        assertThat(shipmentRepository.findByOrderId(orderId))
                .as("nothing should ever have been created for a request that never succeeded")
                .isEmpty();
    }

    private void sendShipmentRequest(long orderId, String customerId) throws Exception {
        ShipmentRequestedEvent request = new ShipmentRequestedEvent(orderId, customerId, Instant.now());
        kafkaTemplate.send("shipment-requests", customerId, objectMapper.writeValueAsString(request)).get(10, TimeUnit.SECONDS);
    }

    private static long uniqueOrderId() {
        return System.nanoTime();
    }

    private Optional<String> pollForMatch(String topic, String groupIdSuffix, Predicate<String> matcher, Duration timeout) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "shipment-request-listener-test-" + groupIdSuffix + "-" + System.nanoTime());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.currentTimeMillis() + timeout.toMillis();
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                for (ConsumerRecord<String, String> record : records) {
                    if (matcher.test(record.value())) {
                        return Optional.of(record.value());
                    }
                }
            }
        }
        return Optional.empty();
    }
}
