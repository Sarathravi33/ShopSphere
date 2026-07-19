package com.shopsphere.orderservice.outbox;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the claim in {@link OutboxPoller}'s Javadoc with a real 3-broker, 6-partition
 * cluster: keying every event by {@code customerId} (the outbox's {@code
 * partition_key}) puts every event for one customer on the same partition, which is
 * what preserves per-customer ordering. Runs against a throwaway topic — created and
 * deleted here — rather than the real {@code order-events} topic, so this test never
 * leaves synthetic data behind in it (same convention as the ADR 0013 leader-election
 * exercise). Uses the real autowired {@link KafkaTemplate}, so this exercises the
 * project's actual producer config (acks=all, idempotence), not a relaxed test double.
 */
@SpringBootTest
class OrderEventPartitioningTest {

    private static final int PARTITION_COUNT = 6;
    private static final List<String> CUSTOMERS = List.of("customer-A", "customer-B", "customer-C", "customer-D");
    private static final int EVENTS_PER_CUSTOMER = 10;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    private String testTopic;

    @BeforeEach
    void createThrowawayTopic() throws Exception {
        testTopic = "order-events-partitioning-test-" + System.nanoTime();
        try (AdminClient admin = AdminClient.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers))) {
            admin.createTopics(List.of(new NewTopic(testTopic, PARTITION_COUNT, (short) 3))).all().get(30, TimeUnit.SECONDS);
        }
    }

    @AfterEach
    void deleteThrowawayTopic() throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers))) {
            admin.deleteTopics(List.of(testTopic)).all().get(30, TimeUnit.SECONDS);
        }
    }

    @Test
    void eventsForTheSameCustomerAlwaysLandOnTheSamePartition() throws Exception {
        int totalEvents = CUSTOMERS.size() * EVENTS_PER_CUSTOMER;
        for (String customerId : CUSTOMERS) {
            for (int i = 0; i < EVENTS_PER_CUSTOMER; i++) {
                kafkaTemplate.send(testTopic, customerId, "event-" + customerId + "-" + i).get(10, TimeUnit.SECONDS);
            }
        }

        Map<String, Set<Integer>> partitionsByCustomer = consumeAll(totalEvents);

        assertThat(partitionsByCustomer).hasSize(CUSTOMERS.size());
        partitionsByCustomer.forEach((customerId, partitions) ->
                assertThat(partitions)
                        .as("every event for %s should land on exactly one partition", customerId)
                        .hasSize(1));
    }

    private Map<String, Set<Integer>> consumeAll(int expectedCount) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "order-event-partitioning-test-" + System.nanoTime());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        Map<String, Set<Integer>> partitionsByKey = new HashMap<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(testTopic));
            int seen = 0;
            long deadline = System.currentTimeMillis() + 30_000;
            while (seen < expectedCount && System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                for (ConsumerRecord<String, String> record : records) {
                    partitionsByKey.computeIfAbsent(record.key(), key -> new HashSet<>()).add(record.partition());
                    seen++;
                }
            }
            assertThat(seen).as("all produced events should have been consumed within the deadline").isEqualTo(expectedCount);
        }
        return partitionsByKey;
    }
}
