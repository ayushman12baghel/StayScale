package com.stayscale.core.lab;

import com.stayscale.core.cache.SearchCacheService;
import com.stayscale.core.cache.SearchCacheService.CacheInspection;
import com.stayscale.core.experiment.ExperimentMetricsService;
import com.stayscale.core.experiment.ExperimentMetricsService.VariantFunnelRow;
import com.stayscale.core.experiment.ExperimentService;
import com.stayscale.core.experiment.ExperimentService.ExperimentAssignment;
import com.stayscale.core.ratelimit.TokenBucketRateLimiter;
import com.stayscale.core.ratelimit.TokenBucketRateLimiter.RateLimitStatus;
import com.stayscale.core.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Live diagnostics and engineering telemetry endpoints powering StayScale's System Lab Inspector.
 */
@RestController
@RequestMapping("/api/v1/lab")
public class LabController {

    private final SearchCacheService searchCacheService;
    private final TokenBucketRateLimiter rateLimiter;
    private final ExperimentService experimentService;
    private final ExperimentMetricsService experimentMetricsService;

    public LabController(
            SearchCacheService searchCacheService,
            TokenBucketRateLimiter rateLimiter,
            ExperimentService experimentService,
            ExperimentMetricsService experimentMetricsService
    ) {
        this.searchCacheService = searchCacheService;
        this.rateLimiter = rateLimiter;
        this.experimentService = experimentService;
        this.experimentMetricsService = experimentMetricsService;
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
                funnel
        );
    }

    @PostMapping("/cache/flush")
    public Map<String, Object> flushSearchCache() {
        long flushed = searchCacheService.evictAllSearchCache();
        return Map.of("flushedKeys", flushed);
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
            List<VariantFunnelRow> abFunnel
    ) {}
}
