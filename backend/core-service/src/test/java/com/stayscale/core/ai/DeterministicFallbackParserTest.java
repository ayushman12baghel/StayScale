package com.stayscale.core.ai;

import com.stayscale.core.dto.ai.ParsedSearchFilters;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DeterministicFallbackParserTest {

    private final SearchFilterSanitizer sanitizer = new SearchFilterSanitizer();
    private final DeterministicFallbackParser parser = new DeterministicFallbackParser(sanitizer);

    @Test
    void extractsCityWeekendDatesBudgetGuestsAndAmenities() {
        LocalDate monday = LocalDate.of(2026, 12, 7);
        var outcome = parser.parse(
                "Romantic beachfront resort in Goa this weekend for 2 guests under ₹6,500 with pool and breakfast",
                monday
        );

        assertTrue(outcome.degradedMode());
        assertEquals("deterministic-fallback", outcome.providerUsed());
        ParsedSearchFilters f = outcome.filters();
        assertEquals("Goa", f.city());
        assertEquals(DayOfWeek.FRIDAY, f.checkIn().getDayOfWeek());
        assertEquals(DayOfWeek.SUNDAY, f.checkOut().getDayOfWeek());
        assertEquals(2, f.guests());
        assertEquals(650_000L, f.maxPriceMinor());
        assertTrue(f.amenities().containsAll(List.of("Pool", "Beachfront", "Breakfast Included")));
    }

    @Test
    void normalizesCityAliasesKBudgetLuxuryAndClampsPastDates() {
        LocalDate today = LocalDate.of(2026, 12, 2);
        var outcome = parser.parse(
                "Luxury 5-star top rated stay in Bangalore for family under 8k from 2020-01-01 to 2020-01-05 with spa and wifi",
                today
        );

        ParsedSearchFilters f = outcome.filters();
        assertEquals("Bengaluru", f.city());
        assertEquals(4, f.guests());
        assertEquals(800_000L, f.maxPriceMinor());
        assertEquals(5, f.minStars());
        assertEquals(8.5, f.minRating());
        assertEquals("rating_desc", f.sort());
        assertFalse(f.checkIn().isBefore(today), "Past dates from query/LLM must be clamped safely to today/future");
        assertTrue(f.amenities().containsAll(List.of("Spa", "Free WiFi")));
    }

    @Test
    void parsesConversationalMaximumPriceAndPeopleQuery() {
        LocalDate today = LocalDate.of(2026, 12, 2);
        var outcome = parser.parse(
                "I am planning trip to goa for 2 people so could u find me an hotel stay with maximum 4000 price",
                today
        );

        ParsedSearchFilters f = outcome.filters();
        assertEquals("Goa", f.city());
        assertEquals(2, f.guests());
        assertEquals(400_000L, f.maxPriceMinor());

        var suffix = parser.parse("Jaipur hotel 6k max for 3 people", today).filters();
        assertEquals("Jaipur", suffix.city());
        assertEquals(3, suffix.guests());
        assertEquals(600_000L, suffix.maxPriceMinor());
    }
}
