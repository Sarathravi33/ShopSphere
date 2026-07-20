package com.shopsphere.notificationservice.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * The crash-safety half of manual-ack processing (docs/adr/0021): a durable record of
 * "this order's completion notification was already sent," surviving a real process
 * restart — unlike an in-memory set, which would forget everything and risk a
 * duplicate send on the very redelivery this mechanism exists to prevent. Backed by
 * Redis rather than a new relational database, the same infra choice cart-service
 * already made (see {@code CartRedisStore}) — no new infrastructure dependency for a
 * single boolean-shaped fact per order.
 */
@Component
public class NotificationIdempotencyStore {

    private static final String KEY_PREFIX = "notification:sent:";

    private final StringRedisTemplate redisTemplate;
    private final Duration ttl;

    public NotificationIdempotencyStore(
            StringRedisTemplate redisTemplate,
            @Value("${notification.idempotency.ttl:P1D}") Duration ttl
    ) {
        this.redisTemplate = redisTemplate;
        this.ttl = ttl;
    }

    /**
     * Atomically marks {@code orderId} as sent and reports whether this call was the
     * one that did it — {@code SETNX}-style semantics via
     * {@link StringRedisTemplate#opsForValue()}'s {@code setIfAbsent}, so two
     * concurrent redeliveries of the same message (from different partitions'
     * consumer threads, or a genuine redelivery race) can never both believe they're
     * first.
     *
     * @return {@code true} if this call newly claimed it (safe to actually send);
     *         {@code false} if it was already claimed (a duplicate — skip the send)
     */
    public boolean markSentIfAbsent(Long orderId) {
        Boolean firstClaim = redisTemplate.opsForValue().setIfAbsent(key(orderId), "1", ttl);
        return Boolean.TRUE.equals(firstClaim);
    }

    public boolean isAlreadySent(Long orderId) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(key(orderId)));
    }

    /** Test/demo-only: clears the idempotency record so a redelivery can be simulated from a clean slate. */
    void clear(Long orderId) {
        redisTemplate.delete(key(orderId));
    }

    private static String key(Long orderId) {
        return KEY_PREFIX + orderId;
    }
}
