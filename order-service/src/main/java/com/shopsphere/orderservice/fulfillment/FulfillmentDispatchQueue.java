package com.shopsphere.orderservice.fulfillment;

import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.Optional;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Orders completed orders for fulfillment dispatch: expedited orders always ahead of
 * standard ones, and within the same tier, earliest-enqueued first — a strict total
 * order, so the queue never has to break a tie arbitrarily.
 *
 * <p>Backed by {@link PriorityBlockingQueue}, the JDK's thread-safe unbounded priority
 * queue. Every {@link com.shopsphere.orderservice.saga.OrderSagaOrchestrator} instance
 * running on the {@code checkout-fanout} pool enqueues into this concurrently as its
 * saga completes; a hand-rolled {@code synchronized} wrapper around a plain
 * {@link java.util.PriorityQueue} would just be re-implementing what the JDK already
 * provides correctly. See docs/adr/0017-fulfillment-dispatch-priority-queue.md.
 */
@Component
public class FulfillmentDispatchQueue {

    /** {@code expedited} sorts true-before-false (reversed natural order), then FIFO by enqueue time. */
    private static final Comparator<FulfillmentTicket> DISPATCH_ORDER = Comparator
            .comparing(FulfillmentTicket::expedited).reversed()
            .thenComparing(FulfillmentTicket::enqueuedAt);

    private final PriorityBlockingQueue<FulfillmentTicket> queue = new PriorityBlockingQueue<>(11, DISPATCH_ORDER);

    public void enqueue(FulfillmentTicket ticket) {
        queue.put(ticket);
    }

    /** Removes and returns the next ticket to dispatch, or empty if none are waiting right now. */
    public Optional<FulfillmentTicket> pollNext() {
        return Optional.ofNullable(queue.poll());
    }

    /** Blocks until a ticket is available, up to the given timeout. */
    public Optional<FulfillmentTicket> pollNext(long timeout, TimeUnit unit) throws InterruptedException {
        return Optional.ofNullable(queue.poll(timeout, unit));
    }

    public int size() {
        return queue.size();
    }
}
