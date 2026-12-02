package com.stayscale.core.dto.ai;

import com.stayscale.core.dto.PagedSearchResponse;

/**
 * Combined AI filter extraction metadata and live Postgres/Redis search results
 * returned by {@code POST /api/v1/hotels/search/natural}.
 */
public record NaturalSearchResponse(
        String originalQuery,
        ParsedSearchFilters parsedFilters,
        PagedSearchResponse results,
        String providerUsed,
        String modelName,
        boolean degradedMode,
        boolean intentCacheHit,
        String circuitBreakerState,
        long parseLatencyMs,
        String explanation
) {}
