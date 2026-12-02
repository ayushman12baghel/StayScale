package com.stayscale.core.dto.ai;

import java.time.LocalDate;
import java.util.List;

/**
 * Validated structured search filters extracted from a natural-language query.
 * Never holds raw SQL; consumed safely by {@code HotelCatalogService}.
 */
public record ParsedSearchFilters(
        String city,
        String query,
        LocalDate checkIn,
        LocalDate checkOut,
        int guests,
        int rooms,
        Long maxPriceMinor,
        Double minRating,
        Integer minStars,
        List<String> amenities,
        String sort
) {}
