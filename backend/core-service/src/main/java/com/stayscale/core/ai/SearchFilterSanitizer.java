package com.stayscale.core.ai;

import com.stayscale.core.dto.ai.ParsedSearchFilters;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Normalizes and clamps LLM- or fallback-extracted search parameters against StayScale's
 * seeded catalog and search guardrails (max 30 nights, guests 1-16, rooms 1-8, future dates).
 */
@Component
public class SearchFilterSanitizer {

    public static final List<String> SUPPORTED_CITIES = List.of(
            "Goa", "Mumbai", "Bengaluru", "Jaipur", "Udaipur", "Manali", "Kochi", "Bangkok"
    );

    public static final List<String> SUPPORTED_AMENITIES = List.of(
            "Free WiFi", "Pool", "Beachfront", "Spa", "Breakfast Included",
            "Gym", "Airport Shuttle", "Mountain View"
    );

    private static final Map<String, String> CITY_ALIASES = Map.ofEntries(
            Map.entry("goa", "Goa"),
            Map.entry("mumbai", "Mumbai"),
            Map.entry("bombay", "Mumbai"),
            Map.entry("bengaluru", "Bengaluru"),
            Map.entry("bangalore", "Bengaluru"),
            Map.entry("blr", "Bengaluru"),
            Map.entry("jaipur", "Jaipur"),
            Map.entry("pink city", "Jaipur"),
            Map.entry("udaipur", "Udaipur"),
            Map.entry("manali", "Manali"),
            Map.entry("kochi", "Kochi"),
            Map.entry("cochin", "Kochi"),
            Map.entry("bangkok", "Bangkok"),
            Map.entry("bkk", "Bangkok")
    );

    private static final Map<String, String> AMENITY_SYNONYMS = Map.ofEntries(
            Map.entry("wifi", "Free WiFi"),
            Map.entry("free wifi", "Free WiFi"),
            Map.entry("wi-fi", "Free WiFi"),
            Map.entry("internet", "Free WiFi"),
            Map.entry("pool", "Pool"),
            Map.entry("swimming pool", "Pool"),
            Map.entry("infinity pool", "Pool"),
            Map.entry("beachfront", "Beachfront"),
            Map.entry("beach", "Beachfront"),
            Map.entry("seafront", "Beachfront"),
            Map.entry("oceanfront", "Beachfront"),
            Map.entry("spa", "Spa"),
            Map.entry("wellness", "Spa"),
            Map.entry("breakfast", "Breakfast Included"),
            Map.entry("breakfast included", "Breakfast Included"),
            Map.entry("gym", "Gym"),
            Map.entry("fitness", "Gym"),
            Map.entry("airport shuttle", "Airport Shuttle"),
            Map.entry("shuttle", "Airport Shuttle"),
            Map.entry("airport", "Airport Shuttle"),
            Map.entry("mountain view", "Mountain View"),
            Map.entry("mountain", "Mountain View"),
            Map.entry("mountains", "Mountain View"),
            Map.entry("himalaya", "Mountain View"),
            Map.entry("hills", "Mountain View")
    );

    private static final Set<String> SUPPORTED_SORTS = Set.of(
            "recommended", "price_asc", "price_desc", "rating_desc"
    );

    public ParsedSearchFilters sanitize(
            String rawCity,
            String rawQuery,
            LocalDate rawCheckIn,
            LocalDate rawCheckOut,
            Integer rawGuests,
            Integer rawRooms,
            Long rawMaxPriceInr,
            Double rawMinRating,
            Integer rawMinStars,
            List<String> rawAmenities,
            String rawSort,
            LocalDate today
    ) {
        String city = normalizeCity(rawCity);
        String query = (rawQuery != null && !rawQuery.isBlank() && rawQuery.trim().length() <= 80)
                ? rawQuery.trim()
                : null;
        if (city != null && query != null && city.equalsIgnoreCase(query)) {
            query = null;
        }

        LocalDate checkIn = (rawCheckIn != null && !rawCheckIn.isBefore(today))
                ? rawCheckIn
                : today.plusDays(1);
        LocalDate checkOut = (rawCheckOut != null && rawCheckOut.isAfter(checkIn))
                ? rawCheckOut
                : checkIn.plusDays(2);
        if (ChronoUnit.DAYS.between(checkIn, checkOut) > 30) {
            checkOut = checkIn.plusDays(30);
        }

        int guests = rawGuests == null ? 2 : Math.min(16, Math.max(1, rawGuests));
        int rooms = rawRooms == null ? 1 : Math.min(8, Math.max(1, rawRooms));
        if (guests < rooms) {
            guests = rooms;
        }

        Long maxPriceMinor = null;
        if (rawMaxPriceInr != null && rawMaxPriceInr > 0) {
            // Protect against small models passing paise instead of rupees or vice-versa.
            long inr = rawMaxPriceInr >= 100_000 ? rawMaxPriceInr / 100L : rawMaxPriceInr;
            long clampedInr = Math.min(200_000L, Math.max(1_000L, inr));
            maxPriceMinor = clampedInr * 100L;
        }

        Double minRating = null;
        if (rawMinRating != null && rawMinRating > 0.0) {
            minRating = Math.min(9.8, Math.max(6.0, rawMinRating));
        }

        Integer minStars = null;
        if (rawMinStars != null && rawMinStars >= 3 && rawMinStars <= 5) {
            minStars = rawMinStars;
        }

        Set<String> cleanAmenities = new LinkedHashSet<>();
        if (rawAmenities != null) {
            for (String item : rawAmenities) {
                if (item == null || item.isBlank()) continue;
                String mapped = AMENITY_SYNONYMS.get(item.trim().toLowerCase(Locale.ROOT));
                if (mapped != null) {
                    cleanAmenities.add(mapped);
                }
            }
        }

        String sort = "recommended";
        if (rawSort != null && SUPPORTED_SORTS.contains(rawSort.trim().toLowerCase(Locale.ROOT))) {
            sort = rawSort.trim().toLowerCase(Locale.ROOT);
        }

        return new ParsedSearchFilters(
                city,
                query,
                checkIn,
                checkOut,
                guests,
                rooms,
                maxPriceMinor,
                minRating,
                minStars,
                new ArrayList<>(cleanAmenities),
                sort
        );
    }

    public String normalizeCity(String rawCity) {
        if (rawCity == null || rawCity.isBlank()) {
            return null;
        }
        String lower = rawCity.trim().toLowerCase(Locale.ROOT);
        if (CITY_ALIASES.containsKey(lower)) {
            return CITY_ALIASES.get(lower);
        }
        for (Map.Entry<String, String> entry : CITY_ALIASES.entrySet()) {
            if (lower.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    public String buildExplanation(ParsedSearchFilters f) {
        List<String> parts = new ArrayList<>();
        parts.add(f.city() != null ? f.city() : "All Destinations");
        parts.add(f.checkIn() + " to " + f.checkOut());
        parts.add(f.guests() + (f.guests() == 1 ? " guest" : " guests") + ", " + f.rooms() + (f.rooms() == 1 ? " room" : " rooms"));
        if (f.maxPriceMinor() != null) {
            parts.add("<= ₹" + (f.maxPriceMinor() / 100L) + "/night");
        }
        if (f.minStars() != null) {
            parts.add(f.minStars() + "+ stars");
        }
        if (f.minRating() != null) {
            parts.add(f.minRating() + "+ score");
        }
        if (f.amenities() != null && !f.amenities().isEmpty()) {
            parts.add(String.join(", ", f.amenities()));
        }
        return String.join(" · ", parts);
    }
}
