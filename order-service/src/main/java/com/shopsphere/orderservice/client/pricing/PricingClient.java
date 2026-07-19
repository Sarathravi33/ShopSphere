package com.shopsphere.orderservice.client.pricing;

import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Load-balanced client to pricing-service's quote endpoint — the saga's pricing step.
 * Resolves {@code http://pricing-service} through Eureka via the {@code @LoadBalanced}
 * {@link RestClient.Builder} in {@link com.shopsphere.orderservice.config.RestClientConfig}.
 */
@Component
public class PricingClient {

    private final RestClient restClient;

    public PricingClient(RestClient.Builder loadBalancedRestClientBuilder) {
        this.restClient = loadBalancedRestClientBuilder.baseUrl("http://pricing-service").build();
    }

    /**
     * Quotes a cart.
     *
     * @throws PricingRejectedException if pricing-service rejects the request (400) —
     *                                   abort the saga before anything is reserved
     */
    public PricingQuoteResponse quote(PricingQuoteRequest request) {
        try {
            return restClient.post()
                    .uri("/api/pricing/quote")
                    .body(request)
                    .retrieve()
                    .body(PricingQuoteResponse.class);
        } catch (RestClientResponseException e) {
            HttpStatusCode status = e.getStatusCode();
            if (status.value() == 400) {
                throw new PricingRejectedException(e.getResponseBodyAsString());
            }
            throw e;
        }
    }
}
