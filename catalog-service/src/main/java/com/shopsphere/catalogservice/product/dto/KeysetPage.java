package com.shopsphere.catalogservice.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Cursor-based page result. {@code nextCursor} is the id to pass as {@code cursor} on
 * the next request; {@code hasMore} is derived from fetching one extra row (limit + 1)
 * rather than a separate COUNT query — see docs/adr/0006-keyset-vs-offset-pagination.md.
 *
 * @param items      the page's rows, at most the requested {@code size}
 * @param nextCursor id to pass as {@code cursor} for the next page; {@code null} when
 *                   {@code hasMore} is {@code false}
 * @param hasMore    whether at least one more row exists beyond this page
 */
@Schema(description = "A cursor-paginated page of results")
public record KeysetPage<T>(
        List<T> items,
        @Schema(example = "92", nullable = true) Long nextCursor,
        @Schema(example = "true") boolean hasMore
) {
}
