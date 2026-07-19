package com.shopsphere.orderservice.client.inventory;

import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Load-balanced client to inventory-service's stock endpoints — the saga's inventory
 * reservation ({@link #decrement}) and compensation ({@link #release}) steps. Resolves
 * {@code http://inventory-service} through Eureka via the {@code @LoadBalanced}
 * {@link RestClient.Builder} in {@link com.shopsphere.orderservice.config.RestClientConfig}.
 */
@Component
public class InventoryClient {

    private final RestClient restClient;

    public InventoryClient(RestClient.Builder loadBalancedRestClientBuilder) {
        this.restClient = loadBalancedRestClientBuilder.baseUrl("http://inventory-service").build();
    }

    /**
     * Reserves stock for a SKU.
     *
     * @return the remaining available quantity after the reservation
     * @throws InventoryNotFoundException if the SKU doesn't exist (404) — abort the
     *                                     saga, there is nothing reserved for this line to compensate
     * @throws InsufficientStockException if there isn't enough stock (409) — abort the
     *                                     saga and compensate any earlier reservations
     * @throws InventoryBusyException     if the per-SKU admission gate timed out (429) — safe to retry
     */
    public int decrement(String sku, int quantity) {
        try {
            InventoryItemResponse response = restClient.post()
                    .uri("/api/inventory/{sku}/decrement", sku)
                    .body(new QuantityRequest(quantity))
                    .retrieve()
                    .body(InventoryItemResponse.class);
            return response.availableQuantity();
        } catch (RestClientResponseException e) {
            throw translate(sku, e);
        }
    }

    /**
     * Releases previously-reserved stock back — the compensating action for a
     * {@link #decrement} made earlier in the same saga. Best-effort from this client's
     * perspective: a failure here means a real oversell risk sits in inventory until
     * reconciled, which is why the orchestrator logs rather than silently swallowing
     * a compensation failure — see {@code OrderSagaOrchestrator}.
     *
     * @throws InventoryNotFoundException if the SKU doesn't exist (404) — shouldn't
     *                                     happen for a SKU we just decremented, but the endpoint can still 404
     */
    public void release(String sku, int quantity) {
        try {
            restClient.post()
                    .uri("/api/inventory/{sku}/release", sku)
                    .body(new QuantityRequest(quantity))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw translate(sku, e);
        }
    }

    private RuntimeException translate(String sku, RestClientResponseException e) {
        HttpStatusCode status = e.getStatusCode();
        if (status.value() == 404) {
            return new InventoryNotFoundException(sku);
        }
        if (status.value() == 409) {
            return new InsufficientStockException(sku);
        }
        if (status.value() == 429) {
            return new InventoryBusyException(sku);
        }
        return e;
    }

    private record QuantityRequest(Integer quantity) {
    }
}
