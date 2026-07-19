package com.shopsphere.pricingservice.pricing;

import com.shopsphere.pricingservice.pricing.dto.PricingRequest;
import com.shopsphere.pricingservice.pricing.dto.PricingResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/pricing")
@Tag(name = "Pricing", description = "Quotes a cart: one discount Strategy plus a stack of add-on Decorators")
public class PricingController {

    private final PricingService pricingService;

    public PricingController(PricingService pricingService) {
        this.pricingService = pricingService;
    }

    /**
     * Quotes a cart.
     *
     * @throws ResponseStatusException 400 if {@code discountValue} is missing for a
     *                                 {@code discountType} that requires it (PERCENTAGE/FLAT_AMOUNT)
     */
    @PostMapping("/quote")
    @Operation(summary = "Quote a cart", description = "Applies exactly one discount Strategy, then stacks any selected add-on Decorators.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Itemized quote"),
            @ApiResponse(responseCode = "400", description = "Validation failed, or discountValue missing for a discountType that requires it")
    })
    public PricingResponse quote(@Valid @RequestBody PricingRequest request) {
        return pricingService.quote(request);
    }
}
