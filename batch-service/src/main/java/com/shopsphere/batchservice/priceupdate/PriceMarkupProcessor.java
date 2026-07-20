package com.shopsphere.batchservice.priceupdate;

import org.springframework.batch.item.ItemProcessor;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** A real (if simple) transformation — not a pass-through copy — so the chunked write actually reflects a computed change, not just a mirror of the input. */
public class PriceMarkupProcessor implements ItemProcessor<StagedPriceUpdateInput, ProductPriceSnapshotRecord> {

    private final BigDecimal markupFactor;

    public PriceMarkupProcessor(double markupFactor) {
        this.markupFactor = BigDecimal.valueOf(markupFactor);
    }

    @Override
    public ProductPriceSnapshotRecord process(StagedPriceUpdateInput input) {
        BigDecimal newPrice = input.price().multiply(markupFactor).setScale(2, RoundingMode.HALF_UP);
        return new ProductPriceSnapshotRecord(input.sku(), input.name(), input.category(), input.price(), newPrice);
    }
}
