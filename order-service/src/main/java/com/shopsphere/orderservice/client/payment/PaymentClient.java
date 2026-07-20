package com.shopsphere.orderservice.client.payment;

import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;

/**
 * Load-balanced client to payment-service's charge endpoint — replaces the Phase 5
 * in-process stub now that payment-service is real (Phase 6). Resolves
 * {@code http://payment-service} through Eureka via the {@code @LoadBalanced}
 * {@link RestClient.Builder} in {@link com.shopsphere.orderservice.config.RestClientConfig}.
 */
@Component
public class PaymentClient {

    private final RestClient restClient;

    public PaymentClient(RestClient.Builder loadBalancedRestClientBuilder) {
        this.restClient = loadBalancedRestClientBuilder.baseUrl("http://payment-service").build();
    }

    /**
     * Charges an order. A business decline is a normal {@link PaymentResult} with
     * {@code approved=false} — not an exception.
     *
     * @throws PaymentServiceBusyException       if a bulkhead (fraud-check or gateway) is saturated (429)
     * @throws PaymentGatewayCircuitOpenException if the gateway CircuitBreaker is open (503)
     * @throws PaymentGatewayFailedException      if the gateway call itself failed (502)
     */
    public PaymentResult charge(Long orderId, BigDecimal amount) {
        try {
            ChargeApiResponse response = restClient.post()
                    .uri("/api/payments/charge")
                    .body(new ChargeApiRequest(orderId, amount))
                    .retrieve()
                    .body(ChargeApiResponse.class);
            return new PaymentResult(response.approved(), response.transactionId());
        } catch (RestClientResponseException e) {
            throw translate(e);
        }
    }

    /**
     * Refunds the most recent approved charge for an order — the Saga's compensation
     * (Phase 7) when shipment creation fails after payment already succeeded.
     *
     * @throws PaymentNotFoundForRefundException if there's no approved payment for this order (404)
     */
    public void refund(Long orderId) {
        try {
            restClient.post()
                    .uri("/api/payments/refund")
                    .body(new RefundApiRequest(orderId))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                throw new PaymentNotFoundForRefundException(orderId);
            }
            throw e;
        }
    }

    private RuntimeException translate(RestClientResponseException e) {
        HttpStatusCode status = e.getStatusCode();
        if (status.value() == 429) {
            return new PaymentServiceBusyException();
        }
        if (status.value() == 503) {
            return new PaymentGatewayCircuitOpenException();
        }
        if (status.value() == 502) {
            return new PaymentGatewayFailedException(e.getResponseBodyAsString());
        }
        return e;
    }

    private record ChargeApiRequest(Long orderId, BigDecimal amount) {
    }

    private record ChargeApiResponse(Long paymentId, boolean approved, String transactionId) {
    }

    private record RefundApiRequest(Long orderId) {
    }
}
