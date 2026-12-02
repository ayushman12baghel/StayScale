package com.stayscale.core.ai;

import com.stayscale.core.dto.ai.ParsedSearchFilters;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.List;

/**
 * Per-request Spring AI {@code @Tool} target exposed to Ollama and Gemini models.
 *
 * <p>Marked {@code returnDirect = true} so Spring AI stops cleanly after capturing the
 * validated structured filter payload instead of burning a second LLM round-trip.
 */
public class StayScaleSearchTools {

    private final LocalDate today;
    private final SearchFilterSanitizer sanitizer;
    private final ObjectMapper objectMapper;
    private ParsedSearchFilters capturedFilters;

    public StayScaleSearchTools(
            LocalDate today,
            SearchFilterSanitizer sanitizer,
            ObjectMapper objectMapper
    ) {
        this.today = today;
        this.sanitizer = sanitizer;
        this.objectMapper = objectMapper;
    }

    @Tool(
            name = "applyHotelSearchFilters",
            description = "Extract structured StayScale hotel search parameters from a traveler's request.",
            returnDirect = true
    )
    public String applyHotelSearchFilters(
            @ToolParam(required = false, description = "Destination city name from: Goa, Mumbai, Bengaluru, Jaipur, Udaipur, Manali, Kochi, Bangkok")
            String city,
            @ToolParam(required = false, description = "Optional neighborhood or landmark keyword if mentioned (e.g. Calangute, Marine Drive, Lake Pichola)")
            String keyword,
            @ToolParam(required = false, description = "Check-in date in ISO format YYYY-MM-DD, today or in the future")
            String checkInIso,
            @ToolParam(required = false, description = "Check-out date in ISO format YYYY-MM-DD strictly after checkInIso")
            String checkOutIso,
            @ToolParam(required = false, description = "Total guest count between 1 and 16")
            Integer guests,
            @ToolParam(required = false, description = "Number of rooms between 1 and 8")
            Integer rooms,
            @ToolParam(required = false, description = "Maximum nightly budget in Indian Rupees (INR), e.g. 6500")
            Long maxPriceInr,
            @ToolParam(required = false, description = "Minimum guest review score between 7.0 and 9.5")
            Double minRating,
            @ToolParam(required = false, description = "Minimum hotel star rating: 3, 4, or 5")
            Integer minStars,
            @ToolParam(required = false, description = "Matching amenities from: Free WiFi, Pool, Beachfront, Spa, Breakfast Included, Gym, Airport Shuttle, Mountain View")
            List<String> amenities,
            @ToolParam(required = false, description = "Sort order: recommended, price_asc, price_desc, or rating_desc")
            String sort
    ) {
        LocalDate checkIn = parseIsoDateOrNull(checkInIso);
        LocalDate checkOut = parseIsoDateOrNull(checkOutIso);

        this.capturedFilters = sanitizer.sanitize(
                city, keyword, checkIn, checkOut, guests, rooms,
                maxPriceInr, minRating, minStars, amenities, sort, today
        );
        return objectMapper.writeValueAsString(this.capturedFilters);
    }

    public ParsedSearchFilters getCapturedFilters() {
        return capturedFilters;
    }

    private LocalDate parseIsoDateOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (Exception ex) {
            return null;
        }
    }
}
