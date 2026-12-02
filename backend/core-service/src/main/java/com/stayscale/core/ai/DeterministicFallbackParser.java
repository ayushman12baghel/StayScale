package com.stayscale.core.ai;

import com.stayscale.core.dto.ai.ParsedSearchFilters;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-dependency deterministic fallback parser activated when Ollama or Gemini is
 * unavailable, slow (&gt; 2.5s), or trips the Resilience4j circuit breaker.
 */
@Component
public class DeterministicFallbackParser implements NaturalQueryParser {

    private static final Pattern BUDGET_PATTERN = Pattern.compile(
            "(?:under|below|max(?:imum)?(?:\\s+(?:nightly\\s+)?(?:price|budget|rate|cost|tariff))?(?:\\s+of)?|upto|up\\s+to|less\\s+than|not\\s+more\\s+than|no\\s+more\\s+than|at\\s+most|within(?:\\s+(?:a\\s+)?budget(?:\\s+of)?)?|capped\\s+at|budget(?:\\s+of)?|<=|<)\\s*(?:₹|rs\\.?|inr)?\\s*([0-9][0-9,]*(?:\\.\\d+)?)\\s*(k)?",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SUFFIX_BUDGET_PATTERN = Pattern.compile(
            "(?:₹|rs\\.?|inr)?\\s*([0-9][0-9,]*(?:\\.\\d+)?)\\s*(k)?\\s*(?:rs\\.?|inr|price)?\\s*(?:max(?:imum)?|budget|or\\s+less)\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern CURRENCY_BUDGET_PATTERN = Pattern.compile(
            "(?:₹|rs\\.?|inr)\\s*([0-9][0-9,]*(?:\\.\\d+)?)\\s*(k)?",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern GUESTS_PATTERN = Pattern.compile(
            "(\\d{1,2})\\s*(?:guests?|adults?|people|persons?|pax|travelers?)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern ROOMS_PATTERN = Pattern.compile(
            "(\\d{1,2})\\s*rooms?",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern NIGHTS_PATTERN = Pattern.compile(
            "(?:for\\s*)?(\\d{1,2})\\s*-?\\s*nights?",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern STARS_PATTERN = Pattern.compile(
            "([3-5])\\s*(?:-|\\+)?\\s*(?:stars?|\\*)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern ISO_DATE_PATTERN = Pattern.compile("\\b(20\\d{2}-\\d{2}-\\d{2})\\b");

    private final SearchFilterSanitizer sanitizer;

    public DeterministicFallbackParser(SearchFilterSanitizer sanitizer) {
        this.sanitizer = sanitizer;
    }

    @Override
    public ParseOutcome parse(String query, LocalDate today) {
        String lower = query.toLowerCase(Locale.ROOT);

        String city = detectCity(lower);
        DatePair dates = detectDates(lower, today);
        Integer guests = detectGuests(lower);
        Integer rooms = detectInt(ROOMS_PATTERN, lower);
        Long maxPriceInr = detectBudgetInr(lower);
        Integer minStars = detectInt(STARS_PATTERN, lower);
        Double minRating = detectMinRating(lower);
        List<String> amenities = detectAmenities(lower);
        String sort = detectSort(lower);

        if (minStars == null && (lower.contains("luxury") || lower.contains("palace") || lower.contains("5*"))) {
            minStars = 5;
        }

        ParsedSearchFilters sanitized = sanitizer.sanitize(
                city,
                null,
                dates.checkIn(),
                dates.checkOut(),
                guests,
                rooms,
                maxPriceInr,
                minRating,
                minStars,
                amenities,
                sort,
                today
        );
        return new ParseOutcome(sanitized, "deterministic-fallback", "regex-date-engine", true);
    }

    private String detectCity(String lower) {
        String direct = sanitizer.normalizeCity(lower);
        if (direct != null) {
            return direct;
        }
        return null;
    }

    private DatePair detectDates(String lower, LocalDate today) {
        List<LocalDate> explicitDates = new ArrayList<>();
        Matcher isoMatcher = ISO_DATE_PATTERN.matcher(lower);
        while (isoMatcher.find() && explicitDates.size() < 2) {
            try {
                explicitDates.add(LocalDate.parse(isoMatcher.group(1)));
            } catch (Exception ignored) {
            }
        }
        if (explicitDates.size() >= 2) {
            return new DatePair(explicitDates.get(0), explicitDates.get(1));
        }

        LocalDate checkIn = explicitDates.size() == 1 ? explicitDates.get(0) : null;
        Integer nights = detectInt(NIGHTS_PATTERN, lower);

        if (checkIn == null) {
            if (lower.contains("tomorrow")) {
                checkIn = today.plusDays(1);
            } else if (lower.contains("next weekend")) {
                LocalDate thisFri = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY));
                checkIn = thisFri.plusWeeks(1);
                if (nights == null) nights = 2;
            } else if (lower.contains("this weekend") || lower.contains("weekend")) {
                checkIn = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY));
                if (nights == null) nights = 2;
            } else if (lower.contains("next week")) {
                checkIn = today.plusDays(7);
            } else if (lower.contains("today") || lower.contains("tonight")) {
                checkIn = today;
            } else {
                checkIn = today.plusDays(1);
            }
        }

        int stayNights = (nights != null && nights >= 1 && nights <= 30) ? nights : 2;
        return new DatePair(checkIn, checkIn.plusDays(stayNights));
    }

    private Integer detectGuests(String lower) {
        Integer explicit = detectInt(GUESTS_PATTERN, lower);
        if (explicit != null) return explicit;
        if (lower.contains("solo")) return 1;
        if (lower.contains("couple") || lower.contains("honeymoon") || lower.contains("romantic")) return 2;
        if (lower.contains("family")) return 4;
        return 2;
    }

    private Long detectBudgetInr(String lower) {
        for (Pattern p : List.of(BUDGET_PATTERN, SUFFIX_BUDGET_PATTERN, CURRENCY_BUDGET_PATTERN)) {
            Matcher m = p.matcher(lower);
            if (m.find()) {
                try {
                    double num = Double.parseDouble(m.group(1).replace(",", ""));
                    if (m.group(2) != null || num < 100.0) {
                        num *= 1000.0;
                    }
                    return Math.round(num);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    private Double detectMinRating(String lower) {
        if (lower.contains("9+") || lower.contains("exceptional") || lower.contains("best reviewed")) {
            return 9.0;
        }
        if (lower.contains("top rated") || lower.contains("highly rated") || lower.contains("excellent") || lower.contains("8.5+")) {
            return 8.5;
        }
        if (lower.contains("good review") || lower.contains("8+")) {
            return 8.0;
        }
        return null;
    }

    private List<String> detectAmenities(String lower) {
        List<String> matched = new ArrayList<>();
        if (lower.contains("wifi") || lower.contains("wi-fi")) matched.add("Free WiFi");
        if (lower.contains("pool")) matched.add("Pool");
        if (lower.contains("beach") || lower.contains("sea") || lower.contains("ocean")) matched.add("Beachfront");
        if (lower.contains("spa") || lower.contains("massage") || lower.contains("wellness")) matched.add("Spa");
        if (lower.contains("breakfast")) matched.add("Breakfast Included");
        if (lower.contains("gym") || lower.contains("fitness")) matched.add("Gym");
        if (lower.contains("shuttle") || lower.contains("airport")) matched.add("Airport Shuttle");
        if (lower.contains("mountain") || lower.contains("hill") || lower.contains("snow") || lower.contains("valley")) {
            matched.add("Mountain View");
        }
        return matched;
    }

    private String detectSort(String lower) {
        if (lower.contains("cheap") || lower.contains("lowest price") || lower.contains("budget")) {
            return "price_asc";
        }
        if (lower.contains("most expensive") || lower.contains("highest price")) {
            return "price_desc";
        }
        if (lower.contains("top rated") || lower.contains("best reviewed") || lower.contains("highest rated")) {
            return "rating_desc";
        }
        return "recommended";
    }

    private Integer detectInt(Pattern p, String lower) {
        Matcher m = p.matcher(lower);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    private record DatePair(LocalDate checkIn, LocalDate checkOut) {}
}
