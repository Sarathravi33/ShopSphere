package com.shopsphere.catalogservice.orderdemo;

import com.shopsphere.catalogservice.orderdemo.dto.DemoOrderResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.util.List;

/**
 * Deliberately exposes both the naive and fixed load paths for the same aggregate —
 * see package-info for why this package exists at all (Phase 1 N+1 exercise, not the
 * real Order domain).
 */
@Service
public class OrderDemoService {

    private final DemoOrderRepository demoOrderRepository;

    public OrderDemoService(DemoOrderRepository demoOrderRepository) {
        this.demoOrderRepository = demoOrderRepository;
    }

    /**
     * The N+1 path, kept only for the reproduction test and never routed from the
     * controller. {@code findById} leaves items and each item's product lazy; touching
     * {@code item.getProduct()} for every item forces one extra SELECT per item.
     */
    @Transactional(readOnly = true)
    public DemoOrderResponse getOrderNaive(Long id) {
        DemoOrder order = demoOrderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No demo order " + id));
        return toResponse(order);
    }

    /**
     * The shipped path — the only one the controller actually calls. One query,
     * items and products already materialized via the @EntityGraph on the repository.
     */
    @Transactional(readOnly = true)
    public DemoOrderResponse getOrderFixed(Long id) {
        DemoOrder order = demoOrderRepository.findByIdWithItemsAndProducts(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No demo order " + id));
        return toResponse(order);
    }

    /** Maps the entity graph to the response shape; this is where the actual lazy-load touches happen for the naive path. */
    private DemoOrderResponse toResponse(DemoOrder order) {
        List<DemoOrderResponse.Item> items = order.getItems().stream()
                .map(item -> new DemoOrderResponse.Item(
                        item.getProduct().getId(),
                        item.getProduct().getName(),
                        item.getQuantity(),
                        item.getPriceAtPurchase()))
                .toList();
        return new DemoOrderResponse(order.getId(), order.getCustomerId(), items);
    }
}
