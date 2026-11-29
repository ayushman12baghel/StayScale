package com.stayscale.core.experiment;

import com.stayscale.core.security.AuthenticatedUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Assigns every user or guest session deterministically to an A/B ranking cohort using
 * 32-bit MurmurHash3 without storing per-request state.
 */
@Service
public class ExperimentService {

    private final String rankingExperimentId;

    public ExperimentService(
            @Value("${stayscale.experiments.ranking-id:ranking_v2}") String rankingExperimentId
    ) {
        this.rankingExperimentId = rankingExperimentId;
    }

    /** Computes deterministic 0..99 bucket assignment (`0..49 -> CONTROL`, `50..99 -> TREATMENT`). */
    public ExperimentAssignment assignRanking(String subjectKey) {
        String normalized = (subjectKey != null && !subjectKey.isBlank())
                ? subjectKey.trim()
                : "guest-demo";
        int hash = Murmur3.hash32(normalized + ":" + rankingExperimentId);
        int bucket = Math.floorMod(hash, 100);
        ExperimentVariant variant = bucket < 50 ? ExperimentVariant.CONTROL : ExperimentVariant.TREATMENT;
        return new ExperimentAssignment(
                rankingExperimentId,
                variant,
                bucket,
                normalized,
                variant.label()
        );
    }

    /**
     * Resolves canonical identity for rate limiting & A/B experimentation:
     * prefers verified JWT user ID so authenticated travelers keep identical cohorts across devices.
     */
    public String resolveSubjectKey(AuthenticatedUser authenticatedUser, String headerUserId, String remoteAddr) {
        if (authenticatedUser != null && authenticatedUser.id() != null && !authenticatedUser.id().isBlank()) {
            return authenticatedUser.id();
        }
        if (headerUserId != null && !headerUserId.isBlank()) {
            return headerUserId.trim();
        }
        if (remoteAddr != null && !remoteAddr.isBlank()) {
            return "ip_" + remoteAddr.trim();
        }
        return "guest-demo";
    }

    public String getRankingExperimentId() {
        return rankingExperimentId;
    }

    public record ExperimentAssignment(
            String experimentId,
            ExperimentVariant variant,
            int bucket,
            String subjectKey,
            String strategyDescription
    ) {}
}
