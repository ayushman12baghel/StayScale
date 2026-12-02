package com.stayscale.core;

import com.stayscale.core.ai.AiIntentCacheService;
import com.stayscale.core.ai.AiIntentCacheService.CachedIntent;
import com.stayscale.core.ai.HybridAiSearchService;
import com.stayscale.core.dto.ai.NaturalSearchRequest;
import com.stayscale.core.dto.ai.NaturalSearchResponse;
import com.stayscale.core.dto.ai.ParsedSearchFilters;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Live Part 5 verification against PostgreSQL (5433) and Redis (6379):
 * verifies offline-LLM Resilience4j circuit-breaker fallback, Redis Intent Cache hits,
 * and real hotel results via HybridAiSearchService.
 */
@SpringBootTest(properties = "stayscale.ai.timeout-ms=500")
class Part5IntegrationTest {

    @Autowired
    private HybridAiSearchService hybridAiSearchService;

    @Autowired
    private AiIntentCacheService intentCacheService;

    @BeforeAll
    static void requireLocalInfra() {
        Assumptions.assumeTrue(isReachable("localhost", 5433) && isReachable("localhost", 6379),
                "Requires local Docker Postgres (5433) and Redis (6379)");
    }

    @AfterEach
    void cleanup() {
        hybridAiSearchService.flushIntentCache();
        hybridAiSearchService.resetCircuitBreaker();
    }

    @Test
    void degradesGracefullyToDeterministicFallbackWhenLlmUnavailableAndReturnsLiveHotels() {
        hybridAiSearchService.flushIntentCache();
        hybridAiSearchService.resetCircuitBreaker();

        NaturalSearchResponse res = hybridAiSearchService.searchNatural(
                new NaturalSearchRequest("Goa beachfront hotel with pool under 9000", 0, 5),
                "usr_demo_ayush"
        );

        assertEquals("Goa", res.parsedFilters().city());
        assertFalse(res.results().items().isEmpty(), "Expected live Goa hotels even in fallback mode");
        assertTrue(res.results().items().stream().allMatch(h -> h.amenities().contains("Pool")));
    }

    @Test
    void repeatedCachedIntentSkipsLlmAndOpensCircuitBreakerAfterFailures() {
        hybridAiSearchService.flushIntentCache();
        hybridAiSearchService.resetCircuitBreaker();

        String query = "Jaipur heritage hotel with spa for 2 guests";
        LocalDate today = LocalDate.now();
        ParsedSearchFilters cachedFilters = new ParsedSearchFilters(
                "Jaipur", null, today.plusDays(2), today.plusDays(4),
                2, 1, 900_000L, null, null, List.of("Spa"), "recommended"
        );
        intentCacheService.put(query, today, new CachedIntent(cachedFilters, "ollama-tool", "qwen2.5:3b"));

        NaturalSearchResponse hit = hybridAiSearchService.searchNatural(
                new NaturalSearchRequest(query, 0, 5),
                "usr_demo_priya"
        );

        assertTrue(hit.intentCacheHit());
        assertEquals("redis-intent-cache", hit.providerUsed());
        assertEquals("qwen2.5:3b", hit.modelName());
        assertFalse(hit.degradedMode());
        assertEquals("Jaipur", hit.parsedFilters().city());
        assertFalse(hit.results().items().isEmpty());

        // Trigger 3 uncached LLM calls while local Ollama is offline -> CircuitBreaker opens
        if (!isReachable("localhost", 11434)) {
            for (int i = 0; i < 3; i++) {
                hybridAiSearchService.searchNatural(
                        new NaturalSearchRequest("Manali cabin test " + i, 0, 2),
                        "usr_demo_ayush"
                );
            }
            assertEquals("OPEN", hybridAiSearchService.getDiagnostics().circuitBreakerState());
        }
    }

    private static boolean isReachable(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 500);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
