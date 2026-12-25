package io.github.dornol.webkit.web.guard;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** Counts on this server alone, so with several servers clients get a multiple of the limit. */
final class MemoryRateLimitStore implements RateLimitStore {

    private static final long CLEANUP_INTERVAL = Duration.ofMinutes(1).toNanos();

    private final Map<String, Counter> counters = new HashMap<>();
    private final LongSupplier clock;
    private long lastCleanup;

    MemoryRateLimitStore(LongSupplier nanoClock) {
        this.clock = nanoClock;
        this.lastCleanup = nanoClock.getAsLong();
    }

    @Override
    public synchronized Usage add(String key, Duration per) {
        long now = clock.getAsLong();
        if (now - lastCleanup >= CLEANUP_INTERVAL) {
            lastCleanup = now;
            counters.values().removeIf(counter -> counter.isExpired(now));
        }
        Counter counter = counters.get(key);
        if (counter == null || counter.isExpired(now)) {
            counter = new Counter(now + per.toNanos());
            counters.put(key, counter);
        }
        counter.count++;
        return new Usage(counter.count, Duration.ofNanos(counter.expiresAt - now));
    }

    synchronized int size() {
        return counters.size();
    }

    private static final class Counter {

        private final long expiresAt;
        private long count;

        Counter(long expiresAt) {
            this.expiresAt = expiresAt;
        }

        boolean isExpired(long now) {
            return now - expiresAt >= 0;
        }
    }
}
