package com.shopsphere.catalogservice.product;

import com.shopsphere.catalogservice.product.dto.KeysetPage;
import com.shopsphere.catalogservice.product.dto.ProductCreateRequest;
import com.shopsphere.catalogservice.product.dto.ProductResponse;
import com.shopsphere.catalogservice.product.search.ProductSearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.net.URI;

/**
 * REST surface for the product catalog.
 *
 * <p>Two read paths matter architecturally here: {@link #search} goes through the
 * {@link ProductSearchService} abstraction (so it can be swapped for a real search
 * engine later without touching this controller — see the {@code search} package's
 * conditional beans), while {@link #getBySku} and {@link #create} talk to
 * {@link ProductRepository} directly, since "fetch/create one product by its natural
 * key" isn't part of the "search" concept those beans model.
 */
@RestController
@RequestMapping("/api/products")
@Validated
@Tag(name = "Products", description = "Catalog search, lookup, and creation")
public class ProductController {

    private final ProductSearchService productSearchService;
    private final ProductRepository productRepository;

    public ProductController(ProductSearchService productSearchService, ProductRepository productRepository) {
        this.productSearchService = productSearchService;
        this.productRepository = productRepository;
    }

    /**
     * Faceted, keyset-paginated product search.
     *
     * <p>All four filters are optional and combine with AND semantics (see
     * {@link ProductSpecifications#fromCriteria}). Pagination is cursor-based, not
     * page-number-based: pass the previous response's {@code nextCursor} as
     * {@code cursor} to fetch the next page — there is no "jump to page N" (see
     * docs/adr/0006-keyset-vs-offset-pagination.md for why).
     *
     * @param category optional exact-match category facet
     * @param minPrice optional inclusive lower price bound
     * @param maxPrice optional inclusive upper price bound
     * @param inStock  when {@code true}, restrict to products with stock &gt; 0;
     *                 {@code false}/absent applies no stock filter
     * @param cursor   last-seen product id from a previous page; omit for the first page
     * @param size     page size, 1-100, defaults to 20
     */
    @GetMapping
    @Operation(summary = "Search products", description = "Faceted search with keyset (cursor) pagination — no OFFSET, no COUNT query.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Page of matching products (possibly empty)")
    })
    public KeysetPage<ProductResponse> search(
            @Parameter(description = "Exact-match category facet, e.g. \"electronics\"")
            @RequestParam(required = false) String category,
            @Parameter(description = "Inclusive lower price bound")
            @RequestParam(required = false) BigDecimal minPrice,
            @Parameter(description = "Inclusive upper price bound")
            @RequestParam(required = false) BigDecimal maxPrice,
            @Parameter(description = "true = only products with stock > 0")
            @RequestParam(required = false) Boolean inStock,
            @Parameter(description = "Cursor from the previous page's nextCursor; omit for the first page")
            @RequestParam(required = false) Long cursor,
            @Parameter(description = "Page size, 1-100")
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        ProductSearchCriteria criteria = new ProductSearchCriteria(category, minPrice, maxPrice, inStock);
        return productSearchService.search(criteria, cursor, size);
    }

    /**
     * Fetches a single product by its SKU (case-insensitive exact match).
     *
     * @param sku the product's unique SKU
     * @return the matching product
     * @throws ResponseStatusException 404 if no product has this SKU
     */
    @GetMapping("/{sku}")
    @Operation(summary = "Get a product by SKU")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Product found"),
            @ApiResponse(responseCode = "404", description = "No product with this SKU")
    })
    public ProductResponse getBySku(@PathVariable String sku) {
        return productRepository.findBySkuIgnoreCase(sku)
                .map(ProductResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No product with sku " + sku));
    }

    /**
     * Creates a new product.
     *
     * <p>Checks for an existing SKU first (clear 409 for the common case), and still
     * relies on the database's {@code UNIQUE} constraint on {@code sku} as the actual
     * race-safe guarantee — two concurrent requests for the same new SKU can both pass
     * the pre-check, but only one insert will succeed; the other surfaces as a 409 via
     * {@link DataIntegrityViolationException} rather than corrupting data.
     *
     * @param request validated product fields
     * @return 201 with the created product and a {@code Location} header pointing at
     *         {@link #getBySku}
     * @throws ResponseStatusException 409 if the SKU already exists
     */
    @PostMapping
    @Operation(summary = "Create a product")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Product created"),
            @ApiResponse(responseCode = "400", description = "Validation failed (blank/negative/missing fields)"),
            @ApiResponse(responseCode = "409", description = "A product with this SKU already exists")
    })
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody ProductCreateRequest request) {
        if (productRepository.findBySkuIgnoreCase(request.sku()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Product with sku " + request.sku() + " already exists");
        }

        Product product;
        try {
            product = productRepository.save(new Product(
                    request.sku(), request.name(), request.description(), request.category(),
                    request.price(), request.stockQuantity(), true));
        } catch (DataIntegrityViolationException raceLostToConcurrentInsert) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Product with sku " + request.sku() + " already exists");
        }

        return ResponseEntity
                .created(URI.create("/api/products/" + product.getSku()))
                .body(ProductResponse.from(product));
    }
}
