package com.stayscale.core.lab;

import com.stayscale.core.ai.HybridAiSearchService;
import com.stayscale.core.ai.HybridAiSearchService.AiDiagnostics;
import com.stayscale.core.cache.SearchCacheService;
import com.stayscale.core.cache.SearchCacheService.CacheInspection;
import com.stayscale.core.config.TraceIdFilter;
import com.stayscale.core.experiment.ExperimentMetricsService;
import com.stayscale.core.experiment.ExperimentMetricsService.VariantFunnelRow;
import com.stayscale.core.experiment.ExperimentService;
import com.stayscale.core.experiment.ExperimentService.ExperimentAssignment;
import com.stayscale.core.outbox.BookingEventPayload;
import com.stayscale.core.outbox.OutboxRepository;
import com.stayscale.core.outbox.OutboxRepository.DltEventSummary;
import com.stayscale.core.outbox.OutboxRepository.OutboxEventSummary;
import com.stayscale.core.outbox.OutboxRepository.OutboxStats;
import com.stayscale.core.outbox.OutboxRepository.ReceiptSummary;
import com.stayscale.core.ratelimit.TokenBucketRateLimiter;
import com.stayscale.core.ratelimit.TokenBucketRateLimiter.RateLimitStatus;
import com.stayscale.core.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Live diagnostics and engineering telemetry endpoints powering StayScale's System Lab Inspector
 * (Parts 3 &amp; 4: Cache-Aside, Token Bucket, A/B Funnel, Outbox Relay, Async Receipts, and Kafka DLT).
 */
@RestController
@RequestMapping("/api/v1/lab")
public class LabController {

    private final SearchCacheService searchCacheService;
    private final TokenBucketRateLimiter rateLimiter;
    private final ExperimentService experimentService;
    private final ExperimentMetricsService experimentMetricsService;
    private final OutboxRepository outboxRepository;
    private final HybridAiSearchService hybridAiSearchService;

    public LabController(
            SearchCacheService searchCacheService,
            TokenBucketRateLimiter rateLimiter,
            ExperimentService experimentService,
            ExperimentMetricsService experimentMetricsService,
            OutboxRepository outboxRepository,
            HybridAiSearchService hybridAiSearchService
    ) {
        this.searchCacheService = searchCacheService;
        this.rateLimiter = rateLimiter;
        this.experimentService = experimentService;
        this.experimentMetricsService = experimentMetricsService;
        this.outboxRepository = outboxRepository;
        this.hybridAiSearchService = hybridAiSearchService;
    }

    @GetMapping("/overview")
    public LabOverviewResponse overview(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestHeader(value = "X-User-Id", required = false) String headerUserId,
            HttpServletRequest req
    ) {
        String subjectKey = experimentService.resolveSubjectKey(currentUser, headerUserId, req.getRemoteAddr());
        ExperimentAssignment assignment = experimentService.assignRanking(subjectKey);
        CacheInspection cache = searchCacheService.inspect();
        RateLimitStatus searchQuota = rateLimiter.inspect("search", subjectKey);
        RateLimitStatus bookingQuota = rateLimiter.inspect("booking", subjectKey);
        List<VariantFunnelRow> funnel = experimentMetricsService.getFunnelSummary();

        return new LabOverviewResponse(
                currentUser != null,
                currentUser != null ? currentUser.email() : null,
                currentUser != null ? currentUser.fullName() : null,
                subjectKey,
                assignment,
                cache,
                searchQuota,
                bookingQuota,
                funnel,
                hybridAiSearchService.getDiagnostics()
        );
    }

    @PostMapping("/cache/flush")
    public Map<String, Object> flushSearchCache() {
        long flushed = searchCacheService.evictAllSearchCache();
        return Map.of("flushedKeys", flushed);
    }

    @PostMapping("/ai/cache/flush")
    public Map<String, Object> flushAiIntentCache() {
        long flushed = hybridAiSearchService.flushIntentCache();
        return Map.of("flushedIntentKeys", flushed);
    }

    /** Returns live Transactional Outbox backlog, dispatched worker receipts, consumer group counts, and DLT records. */
    @GetMapping("/events")
    public Part4EventsResponse events() {
        return new Part4EventsResponse(
                outboxRepository.getStats(),
                outboxRepository.countProcessedByConsumerGroup(),
                outboxRepository.findRecentOutboxEvents(10),
                outboxRepository.findRecentReceipts(10),
                outboxRepository.findRecentDltEvents(10)
        );
    }

    /**
     * Inserts a simulated poison message into {@code outbox_events} so the relay publishes it to Kafka
     * and {@code worker-service} demonstrates 3 exponential retries (1s, 4s, 16s) before routing to {@code .dlt}.
     */
    @PostMapping("/outbox/poison")
    public Map<String, Object> triggerPoisonEvent(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestHeader(value = "X-User-Id", required = false) String headerUserId
    ) {
        UUID eventId = UUID.randomUUID();
        UUID syntheticHotelId = UUID.randomUUID();
        String subject = currentUser != null ? currentUser.id() : (headerUserId != null ? headerUserId : "lab-chaos");
        String email = currentUser != null ? currentUser.email() : "chaos-drill@stayscale.dev";

        BookingEventPayload poison = new BookingEventPayload(
                eventId,
                "POISON_TEST",
                UUID.randomUUID(),
                subject,
                syntheticHotelId,
                "StayScale Chaos Drill Property",
                "Goa",
                UUID.randomUUID(),
                "Synthetic Poison Suite",
                LocalDate.now().plusDays(1),
                LocalDate.now().plusDays(3),
                1,
                2,
                500_000L,
                "INR",
                "Chaos Drill",
                email,
                "PAY-CHAOS",
                "CONTROL",
                1,
                true,
                MDC.get(TraceIdFilter.MDC_TRACE_KEY),
                Instant.now()
        );
        outboxRepository.insertBookingEvent(poison);
        return Map.of(
                "eventId", eventId,
                "eventType", "POISON_TEST",
                "message", "Queued poison event in outbox_events; watch 3x retries (1s -> 4s -> 16s) -> .dlt"
        );
    }

    public record LabOverviewResponse(
            boolean authenticated,
            String userEmail,
            String userFullName,
            String subjectKey,
            ExperimentAssignment experiment,
            CacheInspection cache,
            RateLimitStatus searchRateLimit,
            RateLimitStatus bookingRateLimit,
            List<VariantFunnelRow> abFunnel,
            AiDiagnostics aiStatus
    ) {}

    public record Part4EventsResponse(
            OutboxStats outboxStats,
            Map<String, Long> consumerGroupProcessedCounts,
            List<OutboxEventSummary> recentOutbox,
            List<ReceiptSummary> recentReceipts,
            List<DltEventSummary> recentDlt
    ) {}
}
