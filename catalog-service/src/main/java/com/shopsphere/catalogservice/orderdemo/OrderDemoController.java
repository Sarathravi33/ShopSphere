package com.shopsphere.catalogservice.orderdemo;

import com.shopsphere.catalogservice.orderdemo.dto.DemoOrderResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Namespaced under /demo on purpose — see package-info: this is the N+1 exercise
 * harness, not the real order API that arrives with order-service in Phase 5. There is
 * no create endpoint here deliberately; seed rows directly via SQL (see README.md) —
 * building out a full demo-order API would suggest this is more than a throwaway
 * fixture for one test.
 */
@RestController
@RequestMapping("/api/demo/orders")
@Tag(name = "Demo Orders (N+1 exercise only)", description = "Throwaway harness proving the N+1 fix — not the real order API")
public class OrderDemoController {

    private final OrderDemoService orderDemoService;

    public OrderDemoController(OrderDemoService orderDemoService) {
        this.orderDemoService = orderDemoService;
    }

    /**
     * Fetches a demo order by id, always via the N+1-fixed load path
     * ({@link OrderDemoService#getOrderFixed}) — the naive path exists only for
     * {@code OrderDemoNPlusOneTest}, never routed here.
     *
     * @param id the demo order's id (seed one via the SQL in README.md first)
     */
    @GetMapping("/{id}")
    @Operation(summary = "Get a demo order by id (N+1-safe path)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Demo order found"),
            @ApiResponse(responseCode = "404", description = "No demo order with this id")
    })
    public DemoOrderResponse getById(@PathVariable Long id) {
        return orderDemoService.getOrderFixed(id);
    }
}
