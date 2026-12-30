package com.affiliateos.backend.automation.domain;

import java.time.Duration;
import java.util.Objects;
import java.util.random.RandomGenerator;

/**
 * Exponential retry backoff with a cap and symmetric jitter.
 */
public final class Backoff {

    private Backoff() {
    }

    public static Duration baseDelay(int attempt, Duration base, Duration cap) {
        Objects.requireNonNull(base, "base cannot be null");
        Objects.requireNonNull(cap, "cap cannot be null");
        if (base.isNegative() || cap.isNegative() || base.compareTo(cap) > 0) {
            throw new IllegalArgumentException("Invalid backoff bounds");
        }
        int normalizedAttempt = Math.max(1, attempt);
        long baseMillis = base.toMillis();
        long capMillis = cap.toMillis();
        long delay = baseMillis;
        for (int i = 1; i < normalizedAttempt && delay < capMillis; i++) {
            long doubled = delay * 2;
            delay = doubled < 0 || doubled > capMillis ? capMillis : doubled;
        }
        return Duration.ofMillis(Math.min(delay, capMillis));
    }

    public static Duration nextDelay(
            int attempt,
            Duration base,
            Duration cap,
            double jitterRatio,
            RandomGenerator random
    ) {
        Objects.requireNonNull(random, "random cannot be null");
        if (Double.isNaN(jitterRatio) || jitterRatio < 0 || jitterRatio > 1) {
            throw new IllegalArgumentException("jitterRatio must be between 0 and 1");
        }
        Duration baseDelay = baseDelay(attempt, base, cap);
        if (jitterRatio == 0) {
            return baseDelay;
        }
        double factor = 1 + ((random.nextDouble() * 2) - 1) * jitterRatio;
        long jitteredMillis = Math.round(baseDelay.toMillis() * factor);
        return Duration.ofMillis(Math.max(0, jitteredMillis));
    }
}
