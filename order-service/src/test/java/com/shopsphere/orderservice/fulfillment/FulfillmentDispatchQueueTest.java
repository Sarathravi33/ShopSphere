package com.shopsphere.orderservice.fulfillment;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure unit test, no Spring context — {@link FulfillmentDispatchQueue} is plain
 * {@link java.util.concurrent.PriorityBlockingQueue} usage, testable in isolation.
 */
class FulfillmentDispatchQueueTest {

    @Test
    void expeditedTicketsDispatchBeforeStandardOnesRegardlessOfEnqueueOrder() {
        FulfillmentDispatchQueue queue = new FulfillmentDispatchQueue();

        // Deliberately enqueued out of priority order — standard, standard, expedited,
        // standard, expedited — to prove the queue re-sorts, not just preserves input order.
        queue.enqueue(ticket(1L, false, 10));
        queue.enqueue(ticket(2L, false, 20));
        queue.enqueue(ticket(3L, true, 30));
        queue.enqueue(ticket(4L, false, 40));
        queue.enqueue(ticket(5L, true, 50));

        List<Long> dispatchOrder = new ArrayList<>();
        queue.pollNext().ifPresent(t -> dispatchOrder.add(t.orderId()));
        queue.pollNext().ifPresent(t -> dispatchOrder.add(t.orderId()));
        queue.pollNext().ifPresent(t -> dispatchOrder.add(t.orderId()));
        queue.pollNext().ifPresent(t -> dispatchOrder.add(t.orderId()));
        queue.pollNext().ifPresent(t -> dispatchOrder.add(t.orderId()));

        // Expedited first (3 before 5, since 3 was enqueued earlier), then standard
        // in FIFO order (1, 2, 4).
        assertThat(dispatchOrder).containsExactly(3L, 5L, 1L, 2L, 4L);
        assertThat(queue.pollNext()).isEmpty();
    }

    @Test
    void concurrentProducersNeverLosOrDuplicateATicketAndPriorityStillHolds() throws Exception {
        FulfillmentDispatchQueue queue = new FulfillmentDispatchQueue();
        int producers = 4;
        int standardPerProducer = 50;
        ExecutorService executor = Executors.newFixedThreadPool(producers);
        CountDownLatch allDone = new CountDownLatch(producers);
        AtomicInteger orderIdSequence = new AtomicInteger(1);

        for (int p = 0; p < producers; p++) {
            executor.submit(() -> {
                try {
                    for (int i = 0; i < standardPerProducer; i++) {
                        int id = orderIdSequence.getAndIncrement();
                        queue.enqueue(ticket(id, false, id));
                    }
                } finally {
                    allDone.countDown();
                }
            });
        }
        assertThat(allDone.await(10, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();

        // Two expedited tickets added last — must still surface first despite arriving
        // after every standard one and after every producer thread finished.
        queue.enqueue(ticket(-1L, true, 0));
        queue.enqueue(ticket(-2L, true, 1));

        int totalExpected = producers * standardPerProducer + 2;
        assertThat(queue.size()).isEqualTo(totalExpected);

        List<FulfillmentTicket> drained = new ArrayList<>();
        queue.pollNext().ifPresent(drained::add);
        queue.pollNext().ifPresent(drained::add);
        assertThat(drained).extracting(FulfillmentTicket::expedited).containsExactly(true, true);
        assertThat(drained).extracting(FulfillmentTicket::orderId).containsExactly(-1L, -2L);

        int remaining = 0;
        while (queue.pollNext().isPresent()) {
            remaining++;
        }
        assertThat(remaining).isEqualTo(totalExpected - drained.size());
    }

    private static FulfillmentTicket ticket(long orderId, boolean expedited, long enqueuedAtSeconds) {
        return new FulfillmentTicket(orderId, "customer-" + orderId, expedited, Instant.EPOCH.plusSeconds(enqueuedAtSeconds));
    }
}
