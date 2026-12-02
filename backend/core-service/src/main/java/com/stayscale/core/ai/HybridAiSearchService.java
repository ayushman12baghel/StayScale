package com.stayscale.core.ai;

import com.stayscale.core.ai.AiIntentCacheService.CachedIntent;
import com.stayscale.core.ai.NaturalQueryParser.ParseOutcome;
import com.stayscale.core.dto.PagedSearchResponse;
import com.stayscale.core.dto.ai.NaturalSearchRequest;
import com.stayscale.core.dto.ai.NaturalSearchResponse;
import com.stayscale.core.dto.ai.ParsedSearchFilters;
import com.stayscale.core.service.HotelCatalogService;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Orchestrates StayScale's 3-Tier Hybrid AI Natural-Language Search pipeline:
 * <ol>
 *   <li>Redis Intent Cache lookup (0 LLM calls on repeated queries).</li>
 *   <li>Spring AI {@code @Tool} call via Ollama (local GPU) or Gemini guarded by a Resilience4j
 *       {@link CircuitBreaker} and {@link TimeLimiter} (2.5s timeout ceiling).</li>
 *   <li>Deterministic regex/keyword/date fallback ({@code degradedMode: true}) if the LLM is offline,
 *       slow, or tripped.</li>
 * </ol>
 */
@Service
public class HybridAiSearchService {

    private static final Logger log = LoggerFactory.getLogger(HybridAiSearchService.class);

    private final AiIntentCacheService intentCacheService;
    private final SpringAiChatClientParser llmParser;
    private final DeterministicFallbackParser fallbackParser;
    private final SearchFilterSanitizer sanitizer;
    private final HotelCatalogService catalogService;
    private final CircuitBreaker circuitBreaker;
    private final TimeLimiter timeLimiter;
    private final ExecutorService llmExecutor;
    private final long timeoutMs;

    private final AtomicLong totalQueries = new AtomicLong();
    private final AtomicLong intentCacheHits = new AtomicLong();
    private final AtomicLong llmSuccessCount = new AtomicLong();
    private final AtomicLong fallbackCount = new AtomicLong();

    public HybridAiSearchService(
            AiIntentCacheService intentCacheService,
            SpringAiChatClientParser llmParser,
            DeterministicFallbackParser fallbackParser,
            SearchFilterSanitizer sanitizer,
            HotelCatalogService catalogService,
            @Value("${stayscale.ai.timeout-ms:2500}") long timeoutMs
    ) {
        this.intentCacheService = intentCacheService;
        this.llmParser = llmParser;
        this.fallbackParser = fallbackParser;
        this.sanitizer = sanitizer;
        this.catalogService = catalogService;
        this.timeoutMs = Math.max(250L, timeoutMs);

        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .failureRateThreshold(50f)
                .slidingWindowSize(6)
                .minimumNumberOfCalls(3)
                .waitDurationInOpenState(Duration.ofSeconds(20))
                .permittedNumberOfCallsInHalfOpenState(2)
                .build();
        this.circuitBreaker = CircuitBreaker.of("stayscale-llm-search", cbConfig);

        TimeLimiterConfig tlConfig = TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofMillis(this.timeoutMs))
                .cancelRunningFuture(true)
                .build();
        this.timeLimiter = TimeLimiter.of("stayscale-llm-timeout", tlConfig);
        this.llmExecutor = Executors.newVirtualThreadPerTaskExecutor();
    }

    public NaturalSearchResponse searchNatural(NaturalSearchRequest req, String subjectKey) {
        totalQueries.incrementAndGet();
        String normalizedQuery = req.query().trim().replaceAll("\\s+", " ");
        LocalDate today = LocalDate.now();
        long parseStartNanos = System.nanoTime();

        Optional<CachedIntent> cached = intentCacheService.get(normalizedQuery, today);
        ParseOutcome outcome;
        boolean cacheHit = false;

        if (cached.isPresent()) {
            cacheHit = true;
            intentCacheHits.incrementAndGet();
            CachedIntent entry = cached.get();
            outcome = new ParseOutcome(
                    entry.filters(),
                    "redis-intent-cache",
                    entry.originModel(),
                    false
            );
        } else {
            outcome = executeWithCircuitBreakerAndFallback(normalizedQuery, today);
        }

        long parseLatencyMs = Math.max(1L, (System.nanoTime() - parseStartNanos) / 1_000_000L);
        ParsedSearchFilters f = outcome.filters();

        int page = req.page() != null ? Math.max(0, req.page()) : 0;
        int size = req.size() != null ? Math.min(50, Math.max(1, req.size())) : 10;

        PagedSearchResponse searchResults = catalogService.searchHotels(
                f.city(),
                f.query(),
                f.checkIn(),
                f.checkOut(),
                f.guests(),
                f.rooms(),
                f.maxPriceMinor(),
                f.minRating(),
                f.minStars(),
                f.amenities(),
                f.sort(),
                page,
                size,
                subjectKey
        );

        return new NaturalSearchResponse(
                normalizedQuery,
                f,
                searchResults,
                outcome.providerUsed(),
                outcome.modelName(),
                outcome.degradedMode(),
                cacheHit,
                circuitBreaker.getState().name(),
                parseLatencyMs,
                sanitizer.buildExplanation(f)
        );
    }

    private ParseOutcome executeWithCircuitBreakerAndFallback(String normalizedQuery, LocalDate today) {
        if ("deterministic".equalsIgnoreCase(llmParser.getConfiguredProvider())) {
            fallbackCount.incrementAndGet();
            return fallbackParser.parse(normalizedQuery, today);
        }

        try {
            Callable<ParseOutcome> timedCall = TimeLimiter.decorateFutureSupplier(
                    timeLimiter,
                    () -> CompletableFuture.supplyAsync(() -> llmParser.parse(normalizedQuery, today), llmExecutor)
            );
            Callable<ParseOutcome> guardedCall = CircuitBreaker.decorateCallable(circuitBreaker, timedCall);
            ParseOutcome llmOutcome = guardedCall.call();

            llmSuccessCount.incrementAndGet();
            // Cache only genuine LLM parses so transient fallbacks never shadow recovery once Ollama/Gemini returns.
            intentCacheService.put(normalizedQuery, today,
                    new CachedIntent(llmOutcome.filters(), llmOutcome.providerUsed(), llmOutcome.modelName()));
            return llmOutcome;
        } catch (Exception ex) {
            log.warn("LLM search parser fell back to deterministic parser (cb={}, reason={})",
                    circuitBreaker.getState(), ex.getMessage());
            fallbackCount.incrementAndGet();
            return fallbackParser.parse(normalizedQuery, today);
        }
    }

    public long flushIntentCache() {
        return intentCacheService.flushAll();
    }

    public void resetCircuitBreaker() {
        circuitBreaker.reset();
    }

    public AiDiagnostics getDiagnostics() {
        return new AiDiagnostics(
                llmParser.getConfiguredProvider(),
                llmParser.getActiveModelLabel(),
                llmParser.hasActiveChatModel(),
                circuitBreaker.getState().name(),
                timeoutMs,
                intentCacheService.countActiveKeys(),
                totalQueries.get(),
                intentCacheHits.get(),
                llmSuccessCount.get(),
                fallbackCount.get()
        );
    }

    @PreDestroy
    void shutdown() {
        llmExecutor.shutdownNow();
    }

    public record AiDiagnostics(
            String configuredProvider,
            String activeModel,
            boolean llmBeanActive,
            String circuitBreakerState,
            long timeoutMs,
            int activeIntentCacheKeys,
            long totalQueries,
            long intentCacheHits,
            long llmSuccessCount,
            long fallbackCount
    ) {}
}
