package io.github.dornol.webkit.mvc.guard;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class MemoryIdempotencyStoreTest {

    private static final Duration TTL = Duration.ofSeconds(10);

    private final AtomicLong now = new AtomicLong();
    private final MemoryIdempotencyStore store = new MemoryIdempotencyStore(now::get);

    @Test
    void keepsTheFirstValueUntilItExpires() {
        assertThat(store.putIfAbsent("k", "a", TTL)).isNull();
        assertThat(store.putIfAbsent("k", "b", TTL)).isEqualTo("a");

        now.addAndGet(TTL.toNanos());

        assertThat(store.putIfAbsent("k", "b", TTL)).isNull();
    }

    @Test
    void changesOnlyTheExpectedValue() {
        store.putIfAbsent("k", "a", TTL);

        assertThat(store.replace("k", "other", "b", TTL)).isFalse();
        store.remove("k", "other");
        assertThat(store.replace("k", "a", "b", TTL)).isTrue();
        store.remove("k", "b");
        assertThat(store.putIfAbsent("k", "c", TTL)).isNull();
    }

    @Test
    void removesExpiredEntries() {
        store.putIfAbsent("old", "a", TTL);
        now.addAndGet(Duration.ofMinutes(2).toNanos());

        store.putIfAbsent("new", "a", TTL);

        assertThat(store.size()).isEqualTo(1);
    }
}
