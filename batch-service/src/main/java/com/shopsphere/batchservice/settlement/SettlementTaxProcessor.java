package com.shopsphere.batchservice.settlement;

import org.springframework.batch.item.ItemProcessor;
import org.springframework.beans.factory.annotation.Value;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Aggregation is already done at the SQL level ({@code OrderSettlementInput} arrives
 * with {@code itemsSubtotal} pre-summed) — this processor's job is the tax
 * calculation. {@code simulatedProcessingDelayMs} stands in for a real, more expensive
 * per-order computation at scale, making the partitioned-vs-single-threaded wall-clock
 * benchmark meaningful (docs/adr/0027) — an instant no-op processor wouldn't show a
 * measurable difference regardless of partitioning.
 *
 * <p>{@code FORCE_FAILURE_CUSTOMER_ID} is a deterministic failure sentinel (same
 * pattern as {@code PaymentGatewayClient.FORCED_FAILURE_SENTINEL} and shipping's
 * {@code SIMULATE-SHIPPING-FAILURE}) used to prove chunk-level transaction boundaries
 * and restart-from-last-committed-chunk — see docs/adr/0026.
 */
public class SettlementTaxProcessor implements ItemProcessor<OrderSettlementInput, SettledOrder> {

    public static final String FORCE_FAILURE_CUSTOMER_ID = "FORCE-SETTLEMENT-FAILURE";

    private final BigDecimal taxRate;
    private final long simulatedProcessingDelayMs;
    private final String settlementRun;

    public SettlementTaxProcessor(
            @Value("${batch.settlement.tax-rate:0.08}") double taxRate,
            @Value("${batch.settlement.simulated-processing-delay-ms:5}") long simulatedProcessingDelayMs,
            @Value("#{jobParameters['settlementRun']}") String settlementRun
    ) {
        this.taxRate = BigDecimal.valueOf(taxRate);
        this.simulatedProcessingDelayMs = simulatedProcessingDelayMs;
        this.settlementRun = settlementRun;
    }

    @Override
    public SettledOrder process(OrderSettlementInput input) throws Exception {
        if (FORCE_FAILURE_CUSTOMER_ID.equals(input.customerId())) {
            throw new IllegalStateException("Simulated settlement failure for order " + input.orderId());
        }
        if (simulatedProcessingDelayMs > 0) {
            Thread.sleep(simulatedProcessingDelayMs);
        }
        BigDecimal taxAmount = input.itemsSubtotal().multiply(taxRate).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalSettled = input.itemsSubtotal().add(taxAmount);
        return new SettledOrder(input.orderId(), input.customerId(), input.itemsSubtotal(), taxAmount, totalSettled, settlementRun);
    }
}
