package com.shopsphere.notificationservice.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * A bounded, recent-history log of notifications actually sent — purely for
 * introspection (the {@code GET /api/notifications/recent} endpoint and Postman/live
 * verification); not itself part of the idempotency guarantee (see
 * {@link NotificationIdempotencyStore} for that).
 */
@Component
public class SentNotificationLog {

    private static final String KEY = "notification:recent";
    private static final long MAX_ENTRIES = 50;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public SentNotificationLog(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public void record(SentNotification notification) {
        try {
            String json = objectMapper.writeValueAsString(notification);
            redisTemplate.opsForList().leftPush(KEY, json);
            redisTemplate.opsForList().trim(KEY, 0, MAX_ENTRIES - 1);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize SentNotification " + notification, e);
        }
    }

    public List<SentNotification> recent() {
        List<String> entries = redisTemplate.opsForList().range(KEY, 0, MAX_ENTRIES - 1);
        return (entries == null ? List.<String>of() : entries).stream()
                .map(this::parse)
                .toList();
    }

    private SentNotification parse(String json) {
        try {
            return objectMapper.readValue(json, SentNotification.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Corrupt SentNotification JSON in Redis: " + json, e);
        }
    }
}
