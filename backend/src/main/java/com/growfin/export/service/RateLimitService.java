package com.growfin.export.service;

import com.growfin.export.config.RateLimitProperties;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

public class RateLimitService {

    public record Decision(boolean allowed, long retryAfterSeconds) {
    }

    private record Window(Instant windowEnd, int count) {
    }

    private static final Duration WINDOW_DURATION = Duration.ofMinutes(1);
    private static final int CLEANUP_THRESHOLD = 1024;

    private final RateLimitProperties props;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimitService(RateLimitProperties props) {
        this(props, Clock.systemUTC());
    }

    public RateLimitService(RateLimitProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
    }

    public boolean isEnabled() {
        return props.enabled();
    }

    public Decision tryAcquireLogin(String clientIp) {
        return tryAcquire("login:" + normalize(clientIp), props.loginPerMinute());
    }

    public Decision tryAcquireExport(String username) {
        return tryAcquire("export:" + normalize(username), props.exportPerMinute());
    }

    public Decision tryAcquirePreview(String username) {
        return tryAcquire("preview:" + normalize(username), props.previewPerMinute());
    }

    private Decision tryAcquire(String key, int limit) {
        if (!props.enabled()) {
            return new Decision(true, 0L);
        }

        Instant now = clock.instant();
        if (windows.size() >= CLEANUP_THRESHOLD) {
            windows.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().windowEnd()));
        }

        final long[] retryAfterHolder = new long[1];
        final boolean[] allowedHolder = new boolean[1];

        windows.compute(key, (k, existing) -> {
            if (existing == null || !now.isBefore(existing.windowEnd())) {
                allowedHolder[0] = true;
                retryAfterHolder[0] = 0L;
                return new Window(now.plus(WINDOW_DURATION), 1);
            }
            if (existing.count() < limit) {
                allowedHolder[0] = true;
                retryAfterHolder[0] = 0L;
                return new Window(existing.windowEnd(), existing.count() + 1);
            }
            allowedHolder[0] = false;
            long secondsLeft = Duration.between(now, existing.windowEnd()).toSeconds();
            retryAfterHolder[0] = Math.max(1L, secondsLeft);
            return existing;
        });

        return new Decision(allowedHolder[0], retryAfterHolder[0]);
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? "unknown" : value.trim();
    }
}
