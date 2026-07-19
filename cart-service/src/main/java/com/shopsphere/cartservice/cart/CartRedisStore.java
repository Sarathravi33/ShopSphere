package com.shopsphere.cartservice.cart;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * The durable half of the cart's storage — a cart is just a JSON blob under
 * {@code cart:<cartId>}, with a TTL so abandoned carts expire on their own.
 * Deliberately explicit (a plain {@link StringRedisTemplate} + {@link ObjectMapper}
 * call) rather than a generic {@code RedisTemplate<String, Cart>} with a configured
 * value serializer — one less layer of Spring Data Redis configuration to reason
 * about when reading this code.
 */
@Component
public class CartRedisStore {

    private static final String KEY_PREFIX = "cart:";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Duration ttl;

    public CartRedisStore(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            @Value("${cart.ttl:P7D}") Duration ttl
    ) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.ttl = ttl;
    }

    public Optional<Cart> find(String cartId) {
        String json = redisTemplate.opsForValue().get(key(cartId));
        if (json == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(json, Cart.class));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Corrupt cart JSON in Redis for " + cartId, e);
        }
    }

    public void save(Cart cart) {
        try {
            String json = objectMapper.writeValueAsString(cart);
            redisTemplate.opsForValue().set(key(cart.getCartId()), json, ttl);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize cart " + cart.getCartId(), e);
        }
    }

    public void delete(String cartId) {
        redisTemplate.delete(key(cartId));
    }

    private static String key(String cartId) {
        return KEY_PREFIX + cartId;
    }
}
