package io.github.dornol.webkit.web.guard;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import org.jspecify.annotations.Nullable;

/** For development and tests. Other servers do not see it, and a restart clears it. */
final class MemoryIdempotencyStore implements IdempotencyStore {

    private static final long CLEANUP_INTERVAL = Duration.ofMinutes(1).toNanos();

    private final Map<String, Entry> entries = new HashMap<>();
    private final LongSupplier clock;
    private long lastCleanup;

    MemoryIdempotencyStore(LongSupplier nanoClock) {
        this.clock = nanoClock;
        this.lastCleanup = nanoClock.getAsLong();
    }

    @Override
    public synchronized @Nullable String putIfAbsent(String key, String value, Duration ttl) {
        cleanUp();
        String existing = find(key);
        if (existing == null) {
            put(key, value, ttl);
        }
        return existing;
    }

    @Override
    public synchronized boolean replace(String key, String expected, String value, Duration ttl) {
        if (!expected.equals(find(key))) {
            return false;
        }
        put(key, value, ttl);
        return true;
    }

    @Override
    public synchronized void remove(String key, String expected) {
        if (expected.equals(find(key))) {
            entries.remove(key);
        }
    }

    synchronized int size() {
        return entries.size();
    }

    private @Nullable String find(String key) {
        Entry entry = entries.get(key);
        return entry != null && !entry.isExpired(clock.getAsLong()) ? entry.value : null;
    }

    private void put(String key, String value, Duration ttl) {
        entries.put(key, new Entry(value, clock.getAsLong() + ttl.toNanos()));
    }

    private void cleanUp() {
        long now = clock.getAsLong();
        if (now - lastCleanup >= CLEANUP_INTERVAL) {
            lastCleanup = now;
            entries.values().removeIf(entry -> entry.isExpired(now));
        }
    }

    private record Entry(String value, long expiresAt) {

        boolean isExpired(long now) {
            return now - expiresAt >= 0;
        }
    }
}
