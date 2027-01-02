package com.growfin.export.service;

import com.growfin.export.config.RateLimitProperties;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitServiceTest {

    private static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advanceSeconds(long seconds) {
            this.instant = this.instant.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    @Test
    void loginLimitIsPerIpAndResetsAfterOneMinute() {
        var clock = new MutableClock(Instant.parse("2027-01-01T00:00:00Z"));
        var service = new RateLimitService(new RateLimitProperties(true, 10, 10, 30, 5, 30), clock);

        for (int i = 0; i < 10; i++) {
            assertThat(service.tryAcquireLogin("10.0.0.1").allowed()).isTrue();
        }
        var blocked = service.tryAcquireLogin("10.0.0.1");
        assertThat(blocked.allowed()).isFalse();
        assertThat(blocked.retryAfterSeconds()).isBetween(1L, 60L);

        // Different IP is unaffected
        assertThat(service.tryAcquireLogin("10.0.0.2").allowed()).isTrue();

        // Resets after 60 seconds
        clock.advanceSeconds(60);
        assertThat(service.tryAcquireLogin("10.0.0.1").allowed()).isTrue();
    }

    @Test
    void exportAndPreviewLimitsAreIndependentPerUser() {
        var clock = new MutableClock(Instant.parse("2027-01-01T00:00:00Z"));
        var service = new RateLimitService(new RateLimitProperties(true, 10, 10, 30, 5, 30), clock);

        for (int i = 0; i < 10; i++) {
            assertThat(service.tryAcquireExport("alice").allowed()).isTrue();
        }
        assertThat(service.tryAcquireExport("alice").allowed()).isFalse();
        assertThat(service.tryAcquireExport("bob").allowed()).isTrue();

        for (int i = 0; i < 30; i++) {
            assertThat(service.tryAcquirePreview("alice").allowed()).isTrue();
        }
        assertThat(service.tryAcquirePreview("alice").allowed()).isFalse();
        assertThat(service.tryAcquirePreview("bob").allowed()).isTrue();
    }

    @Test
    void disabledRateLimiterAllowsAllRequests() {
        var service = new RateLimitService(new RateLimitProperties(false, 1, 1, 1, 5, 30));

        for (int i = 0; i < 20; i++) {
            assertThat(service.tryAcquireLogin("10.0.0.1").allowed()).isTrue();
            assertThat(service.tryAcquireExport("alice").allowed()).isTrue();
            assertThat(service.tryAcquirePreview("alice").allowed()).isTrue();
        }
    }
}
