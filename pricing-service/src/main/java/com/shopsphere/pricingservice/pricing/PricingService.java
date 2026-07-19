package com.shopsphere.pricingservice.pricing;

import com.shopsphere.pricingservice.pricing.addon.AddOn;
import com.shopsphere.pricingservice.pricing.addon.ExtendedWarrantyDecorator;
import com.shopsphere.pricingservice.pricing.addon.GiftWrapDecorator;
import com.shopsphere.pricingservice.pricing.addon.InsuranceDecorator;
import com.shopsphere.pricingservice.pricing.addon.PriceComponent;
import com.shopsphere.pricingservice.pricing.addon.BasePriceComponent;
import com.shopsphere.pricingservice.pricing.discount.BogoDiscountStrategy;
import com.shopsphere.pricingservice.pricing.discount.DiscountStrategy;
import com.shopsphere.pricingservice.pricing.discount.DiscountType;
import com.shopsphere.pricingservice.pricing.discount.FlatAmountDiscountStrategy;
import com.shopsphere.pricingservice.pricing.discount.NoDiscountStrategy;
import com.shopsphere.pricingservice.pricing.discount.PercentageDiscountStrategy;
import com.shopsphere.pricingservice.pricing.dto.PricingRequest;
import com.shopsphere.pricingservice.pricing.dto.PricingResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Ties the two patterns together: exactly one {@link DiscountStrategy} resolved and
 * applied to the subtotal, then zero-or-more add-ons folded into a
 * {@link PriceComponent} decorator chain around the result. Neither concept knows
 * about the other — the discount doesn't know add-ons exist, and each add-on decorator
 * doesn't know or care which discount (if any) was applied before it.
 */
@Service
public class PricingService {

    public PricingResponse quote(PricingRequest request) {
        List<LineItem> items = request.lineItems().stream()
                .map(li -> new LineItem(li.productId(), li.unitPrice(), li.quantity()))
                .toList();

        BigDecimal subtotal = DiscountStrategy.subtotal(items);
        DiscountStrategy strategy = resolveStrategy(request.discountType(), request.discountValue());
        BigDecimal discount = strategy.calculateDiscount(items);
        BigDecimal afterDiscount = subtotal.subtract(discount);

        PriceComponent component = new BasePriceComponent(afterDiscount);
        List<PricingResponse.AddOnLine> addOnLines = new ArrayList<>();
        for (AddOn addOn : Optional.ofNullable(request.addOns()).orElse(List.of())) {
            component = stack(component, addOn);
            addOnLines.add(new PricingResponse.AddOnLine(component.getDescription(), addOn.getFee()));
        }

        return new PricingResponse(subtotal, discount, afterDiscount, addOnLines, component.getPrice());
    }

    /**
     * One {@link DiscountStrategy}, chosen by {@code type} — never a combination.
     * {@code PERCENTAGE}/{@code FLAT_AMOUNT} require {@code value} to be supplied
     * (there's no sensible default percentage or amount); {@code NONE}/{@code BOGO}
     * ignore it entirely.
     */
    private DiscountStrategy resolveStrategy(DiscountType type, BigDecimal value) {
        return switch (type) {
            case NONE -> new NoDiscountStrategy();
            case PERCENTAGE -> new PercentageDiscountStrategy(requireValue(type, value));
            case FLAT_AMOUNT -> new FlatAmountDiscountStrategy(requireValue(type, value));
            case BOGO -> new BogoDiscountStrategy();
        };
    }

    private BigDecimal requireValue(DiscountType type, BigDecimal value) {
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "discountValue is required for discountType " + type);
        }
        return value;
    }

    /** Wraps {@code component} in the decorator matching {@code addOn} — the stacking step of the chain. */
    private PriceComponent stack(PriceComponent component, AddOn addOn) {
        return switch (addOn) {
            case GIFT_WRAP -> new GiftWrapDecorator(component, addOn.getFee());
            case EXTENDED_WARRANTY -> new ExtendedWarrantyDecorator(component, addOn.getFee());
            case INSURANCE -> new InsuranceDecorator(component, addOn.getFee());
        };
    }
}
