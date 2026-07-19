package com.shopsphere.orderservice.checkout;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure unit test, no Spring context — proves the exact bounded-queue +
 * {@code CallerRunsPolicy} behavior {@link CheckoutExecutorConfig} configures, using
 * the same construction with smaller numbers (core = max = 2, queue = 2) so the pool
 * and queue can be deliberately saturated with a small, deterministic task count
 * instead of a timing-dependent load test.
 *
 * <p>Sequencing is controlled entirely by latches, not sleeps: two long-running tasks
 * occupy both pool threads, two more fill the (non-blocking) bounded queue, and a
 * fifth submission — with nothing left to run it — must fall to the rejection handler.
 */
class CheckoutExecutorPolicyTest {

    @Test
    void fifthTaskRunsOnTheCallingThreadOnceThePoolAndQueueAreBothFull() throws Exception {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                2, 2,
                60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(2),
                runnable -> new Thread(runnable, "checkout-fanout-test"),
                new ThreadPoolExecutor.CallerRunsPolicy());

        CountDownLatch bothWorkersStarted = new CountDownLatch(2);
        CountDownLatch releaseWorkers = new CountDownLatch(1);
        CountDownLatch queuedTasksDone = new CountDownLatch(2);

        Runnable filler = () -> {
            bothWorkersStarted.countDown();
            awaitQuietly(releaseWorkers);
        };
        executor.execute(filler);
        executor.execute(filler);
        assertThat(bothWorkersStarted.await(2, TimeUnit.SECONDS))
                .as("both pool threads should be occupied before the queue is exercised")
                .isTrue();

        Runnable queued = queuedTasksDone::countDown;
        executor.execute(queued);
        executor.execute(queued);
        // Both worker threads are blocked on the gate, so these two sit in the queue
        // untouched — deterministic, no race, since ArrayBlockingQueue.offer() inside
        // execute() is synchronous and non-blocking.
        assertThat(executor.getQueue()).hasSize(2);
        assertThat(executor.getPoolSize()).isEqualTo(2);

        String mainThreadName = Thread.currentThread().getName();
        AtomicReference<String> fifthTaskRanOnThread = new AtomicReference<>();
        executor.execute(() -> fifthTaskRanOnThread.set(Thread.currentThread().getName()));

        // CallerRunsPolicy runs the rejected task synchronously, inline, before
        // execute() returns — no waiting required to observe this.
        assertThat(fifthTaskRanOnThread.get())
                .as("the 5th task should run on the caller's own thread, not a pool thread")
                .isEqualTo(mainThreadName);
        assertThat(executor.getPoolSize()).as("CallerRunsPolicy must not grow the pool beyond its max").isEqualTo(2);
        assertThat(executor.getQueue()).as("the queue is untouched by a caller-run task").hasSize(2);

        releaseWorkers.countDown();
        assertThat(queuedTasksDone.await(5, TimeUnit.SECONDS))
                .as("the two queued tasks should eventually run once a worker frees up")
                .isTrue();

        executor.shutdown();
        assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
