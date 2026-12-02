package com.stayscale.core.controller;

import com.stayscale.core.ai.HybridAiSearchService;
import com.stayscale.core.dto.CitySummaryResponse;
import com.stayscale.core.dto.HotelDetailResponse;
import com.stayscale.core.dto.PagedSearchResponse;
import com.stayscale.core.dto.ai.NaturalSearchRequest;
import com.stayscale.core.dto.ai.NaturalSearchResponse;
import com.stayscale.core.experiment.ExperimentService;
import com.stayscale.core.ratelimit.TokenBucketRateLimiter;
import com.stayscale.core.ratelimit.TokenBucketRateLimiter.RateLimitDecision;
import com.stayscale.core.security.AuthenticatedUser;
import com.stayscale.core.service.HotelCatalogService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Public REST endpoints for browsing destinations, searching available hotels with Redis cache-aside,
 * token-bucket rate limiting, Murmur3 A/B ranking, and viewing room-level availability.
 */
@RestController
@RequestMapping("/api/v1/hotels")
public class HotelSearchController {

    private final HotelCatalogService catalogService;
    private final HybridAiSearchService hybridAiSearchService;
    private final TokenBucketRateLimiter rateLimiter;
    private final ExperimentService experimentService;

    public HotelSearchController(
            HotelCatalogService catalogService,
            HybridAiSearchService hybridAiSearchService,
            TokenBucketRateLimiter rateLimiter,
            ExperimentService experimentService
    ) {
        this.catalogService = catalogService;
        this.hybridAiSearchService = hybridAiSearchService;
        this.rateLimiter = rateLimiter;
        this.experimentService = experimentService;
    }

    /** Lists all cities with hotel counts, starting prices, and average map centers. */
    @GetMapping("/cities")
    public List<CitySummaryResponse> listCities() {
        return catalogService.listCities();
    }

    /**
     * Multi-criteria search across available hotels with Redis Token Bucket protection,
     * cache-aside lookup headers, and deterministic A/B cohort ranking.
     */
    @GetMapping("/search")
    public ResponseEntity<PagedSearchResponse> searchHotels(
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkIn,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOut,
            @RequestParam(defaultValue = "2") int guests,
            @RequestParam(defaultValue = "1") int rooms,
            @RequestParam(required = false) Long maxPrice,
            @RequestParam(required = false) Double minRating,
            @RequestParam(required = false) Integer minStars,
            @RequestParam(required = false) List<String> amenities,
            @RequestParam(defaultValue = "recommended") String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size,
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestHeader(value = "X-User-Id", required = false) String headerUserId,
            HttpServletRequest servletRequest
    ) {
        String subjectKey = experimentService.resolveSubjectKey(
                currentUser, headerUserId, servletRequest != null ? servletRequest.getRemoteAddr() : null);

        RateLimitDecision quota = rateLimiter.consumeOrThrow("search", subjectKey);
        PagedSearchResponse result = catalogService.searchHotels(
                city, query, checkIn, checkOut, guests, rooms,
                maxPrice, minRating, minStars, amenities, sort, page, size, subjectKey
        );

        return ResponseEntity.ok()
                .header("X-Cache-Status", result.cacheStatus())
                .header("X-Experiment-Variant", result.experimentVariant())
                .header("X-Experiment-Bucket", String.valueOf(result.experimentBucket()))
                .header("X-RateLimit-Limit", String.valueOf(quota.limit()))
                .header("X-RateLimit-Remaining", String.valueOf(quota.remaining()))
                .body(result);
    }

    /**
     * Hybrid AI Natural-Language Search: resolves intent via Redis Intent Cache -> Spring AI
     * (@Tool with Ollama/Gemini) -> Resilience4j Circuit Breaker deterministic fallback,
     * then executes standard indexed search &amp; A/B ranking.
     */
    @PostMapping("/search/natural")
    public ResponseEntity<NaturalSearchResponse> searchHotelsNatural(
            @Valid @RequestBody NaturalSearchRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestHeader(value = "X-User-Id", required = false) String headerUserId,
            HttpServletRequest servletRequest
    ) {
        String subjectKey = experimentService.resolveSubjectKey(
                currentUser, headerUserId, servletRequest != null ? servletRequest.getRemoteAddr() : null);
        RateLimitDecision quota = rateLimiter.consumeOrThrow("search", subjectKey);
        NaturalSearchResponse response = hybridAiSearchService.searchNatural(request, subjectKey);
        PagedSearchResponse r = response.results();

        return ResponseEntity.ok()
                .header("X-AI-Provider", response.providerUsed())
                .header("X-AI-Degraded", String.valueOf(response.degradedMode()))
                .header("X-AI-Cache", response.intentCacheHit() ? "HIT" : "MISS")
                .header("X-Cache-Status", r.cacheStatus())
                .header("X-Experiment-Variant", r.experimentVariant())
                .header("X-Experiment-Bucket", String.valueOf(r.experimentBucket()))
                .header("X-RateLimit-Limit", String.valueOf(quota.limit()))
                .header("X-RateLimit-Remaining", String.valueOf(quota.remaining()))
                .body(response);
    }

    /** Returns full details and room-by-room availability for a single hotel UUID. */
    @GetMapping("/{id}")
    public HotelDetailResponse getHotelDetail(
            @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkIn,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOut,
            @RequestParam(defaultValue = "2") int guests,
            @RequestParam(defaultValue = "1") int rooms
    ) {
        return catalogService.getHotelDetail(id, checkIn, checkOut, guests, rooms);
    }
}
