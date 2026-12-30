package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.domain.Backoff;
import com.affiliateos.backend.automation.domain.TaskErrorCategory;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class BackoffAndErrorCategoryTests {

    @Test
    void exponentialBackoffGrowsAndCaps() {
        Duration base = Duration.ofSeconds(5);
        Duration cap = Duration.ofSeconds(300);
        assertEquals(Duration.ofSeconds(5), Backoff.baseDelay(1, base, cap));
        assertEquals(Duration.ofSeconds(10), Backoff.baseDelay(2, base, cap));
        assertEquals(Duration.ofSeconds(20), Backoff.baseDelay(3, base, cap));
        assertEquals(Duration.ofSeconds(160), Backoff.baseDelay(6, base, cap));
        assertEquals(cap, Backoff.baseDelay(7, base, cap));
        assertEquals(cap, Backoff.baseDelay(20, base, cap));
        assertEquals(base, Backoff.baseDelay(0, base, cap));
    }

    @Test
    void jitterStaysWithinTwentyPercentBounds() {
        Duration base = Duration.ofSeconds(10);
        assertEquals(base, Backoff.nextDelay(1, base, Duration.ofSeconds(300), 0, new Random(1)));
        Random random = new Random(42);
        for (int i = 0; i < 200; i++) {
            Duration delay = Backoff.nextDelay(1, base, Duration.ofSeconds(300), 0.2, random);
            assertTrue(delay.compareTo(Duration.ofSeconds(8)) >= 0, "delay below lower bound: " + delay);
            assertTrue(delay.compareTo(Duration.ofSeconds(12)) <= 0, "delay above upper bound: " + delay);
        }
        assertThrows(IllegalArgumentException.class,
                () -> Backoff.baseDelay(1, Duration.ofSeconds(10), Duration.ofSeconds(5)));
        assertThrows(IllegalArgumentException.class,
                () -> Backoff.nextDelay(1, base, Duration.ofSeconds(300), 1.5, random));
    }

    @Test
    void errorCategoryMapsRetryability() {
        assertFalse(TaskErrorCategory.effectiveRetryable("VALIDATION_ERROR", true));
        assertFalse(TaskErrorCategory.effectiveRetryable("AUTHORIZATION_ERROR", true));
        assertFalse(TaskErrorCategory.effectiveRetryable("CONFLICT", true));
        assertFalse(TaskErrorCategory.effectiveRetryable("PERMANENT_FAILURE", true));
        assertFalse(TaskErrorCategory.effectiveRetryable("DATA_INTEGRITY_ERROR", true));
        assertTrue(TaskErrorCategory.effectiveRetryable("PROVIDER_ERROR", true));
        assertTrue(TaskErrorCategory.effectiveRetryable("RATE_LIMITED", true));
        assertTrue(TaskErrorCategory.effectiveRetryable("TIMEOUT", true));
        assertTrue(TaskErrorCategory.effectiveRetryable("TRANSIENT_FAILURE", true));
        assertFalse(TaskErrorCategory.effectiveRetryable("PROVIDER_ERROR", false));
        assertTrue(TaskErrorCategory.effectiveRetryable("HANDLER_UNEXPECTED", true));
        assertFalse(TaskErrorCategory.effectiveRetryable("HANDLER_UNEXPECTED", false));
        assertTrue(TaskErrorCategory.fromCode("provider_error").isPresent());
        assertTrue(TaskErrorCategory.fromCode("NOT_A_CATEGORY").isEmpty());
        assertEquals(10, TaskErrorCategory.values().length);
        assertTrue(TaskErrorCategory.DATA_INTEGRITY_ERROR.immediateDead());
    }
}
