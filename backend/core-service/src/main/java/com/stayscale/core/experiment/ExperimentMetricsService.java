package com.stayscale.core.experiment;

import com.stayscale.core.repository.BookingRepository;
import com.stayscale.core.repository.BookingRepository.VariantBookingStats;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks A/B experiment funnel progression per variant ({@link ExperimentVariant}):
 * Redis atomic counters for top-of-funnel Searches &amp; Holds paired with PostgreSQL
 * durable confirmed booking counts &amp; average stay spend.
 */
@Service
public class ExperimentMetricsService {

    private final StringRedisTemplate redis;
    private final BookingRepository bookingRepository;
    private final ExperimentService experimentService;
    private final Map<String, AtomicLong> localFallbackCounters = new ConcurrentHashMap<>();

    public ExperimentMetricsService(
            StringRedisTemplate redis,
            BookingRepository bookingRepository,
            ExperimentService experimentService
    ) {
        this.redis = redis;
        this.bookingRepository = bookingRepository;
        this.experimentService = experimentService;
    }

    public void recordSearch(ExperimentVariant variant) {
        incrementCounter(variant, "searches");
    }

    public void recordHold(ExperimentVariant variant) {
        incrementCounter(variant, "holds");
    }

    public List<VariantFunnelRow> getFunnelSummary() {
        Map<ExperimentVariant, VariantBookingStats> dbStats = new EnumMap<>(ExperimentVariant.class);
        for (VariantBookingStats row : bookingRepository.findExperimentBookingStats()) {
            try {
                ExperimentVariant v = ExperimentVariant.valueOf(row.variant());
                dbStats.put(v, row);
            } catch (IllegalArgumentException ignored) {
            }
        }

        List<VariantFunnelRow> rows = new ArrayList<>();
        for (ExperimentVariant variant : ExperimentVariant.values()) {
            long searches = readCounter(variant, "searches");
            long holds = readCounter(variant, "holds");
            VariantBookingStats db = dbStats.getOrDefault(
                    variant, new VariantBookingStats(variant.name(), 0L, 0L, 0L));
            long confirmed = db.confirmedCount();
            long cancelled = db.cancelledCount();
            long denominator = Math.max(searches, confirmed);
            double conversionPct = denominator == 0
                    ? 0.0
                    : Math.round((confirmed * 1000.0) / denominator) / 10.0;

            rows.add(new VariantFunnelRow(
                    variant.name(),
                    variant.label(),
                    searches,
                    holds,
                    confirmed,
                    cancelled,
                    conversionPct,
                    db.avgConfirmedTotalMinor()
            ));
        }
        return rows;
    }

    private void incrementCounter(ExperimentVariant variant, String stage) {
        String key = metricKey(variant, stage);
        localFallbackCounters.computeIfAbsent(key, k -> new AtomicLong()).incrementAndGet();
        try {
            redis.opsForValue().increment(key);
        } catch (DataAccessException ignored) {
        }
    }

    private long readCounter(ExperimentVariant variant, String stage) {
        String key = metricKey(variant, stage);
        try {
            String raw = redis.opsForValue().get(key);
            if (raw != null && !raw.isBlank()) {
                return Long.parseLong(raw);
            }
        } catch (DataAccessException | NumberFormatException ignored) {
        }
        AtomicLong local = localFallbackCounters.get(key);
        return local != null ? local.get() : 0L;
    }

    private String metricKey(ExperimentVariant variant, String stage) {
        return "stayscale:ab:" + experimentService.getRankingExperimentId()
                + ":" + variant.name().toLowerCase() + ":" + stage;
    }

    public record VariantFunnelRow(
            String variant,
            String strategyLabel,
            long searches,
            long holds,
            long confirmedBookings,
            long cancelledBookings,
            double conversionRatePct,
            long avgBookingValueMinor
    ) {}
}
