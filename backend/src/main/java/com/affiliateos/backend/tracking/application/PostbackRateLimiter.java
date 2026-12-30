package com.affiliateos.backend.tracking.application;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory fixed-window limiter (window anchored at the first request of a key,
 * 60s). Single-instance only; a Phase A safeguard against postback bursts.
 */
@Component
public class PostbackRateLimiter {

    private static final long WINDOW_MILLIS = 60_000L;

    private final int limitPerMinute;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public PostbackRateLimiter(PostbackProperties properties, Clock clock) {
        this.limitPerMinute = Math.max(1, properties.rateLimitPerMinute());
        this.clock = clock;
    }

    public boolean tryAcquire(String key) {
        String effectiveKey = key == null || key.isBlank() ? "unknown" : key;
        long now = clock.millis();
        Window window = windows.computeIfAbsent(effectiveKey, ignored -> new Window(now));
        synchronized (window) {
            if (now - window.startMillis >= WINDOW_MILLIS) {
                window.startMillis = now;
                window.count = 0;
            }
            window.count++;
            return window.count <= limitPerMinute;
        }
    }

    private static final class Window {
        private long startMillis;
        private int count;

        private Window(long startMillis) {
            this.startMillis = startMillis;
        }
    }
}
