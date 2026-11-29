package com.stayscale.core.exception;

/**
 * Thrown when a client exhausts its Redis Token Bucket quota and should back off.
 */
public class RateLimitExceededException extends RuntimeException {

    private final long retryAfterSeconds;
    private final int limit;
    private final int remaining;

    public RateLimitExceededException(String message, long retryAfterSeconds, int limit, int remaining) {
        super(message);
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
        this.limit = limit;
        this.remaining = Math.max(0, remaining);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    public int getLimit() {
        return limit;
    }

    public int getRemaining() {
        return remaining;
    }
}
