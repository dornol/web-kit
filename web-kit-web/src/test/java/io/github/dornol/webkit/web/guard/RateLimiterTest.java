package io.github.dornol.webkit.web.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.dornol.webkit.web.internal.RateLimitException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class RateLimiterTest {

    private static final Duration MINUTE = Duration.ofMinutes(1);

    private final AtomicLong nanos = new AtomicLong();

    private static RateLimiter limiter(@Nullable RateLimitStore store, String application) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        if (store != null) {
            beans.addBean("store", store);
        }
        return new RateLimiter(beans.getBeanProvider(RateLimitStore.class), application);
    }

    @Test
    void allowsTheGivenNumberInTheGivenTime() {
        RateLimiter limiter = limiter(new MemoryRateLimitStore(nanos::get), "shop");
        limiter.acquire("sms", "010", 2, MINUTE);
        nanos.addAndGet(Duration.ofSeconds(20).toNanos());
        limiter.acquire("sms", "010", 2, MINUTE);
        assertThatThrownBy(() -> limiter.acquire("sms", "010", 2, MINUTE))
                .isInstanceOfSatisfying(RateLimitException.class, ex -> {
                    assertThat(ex.getStatusCode().value()).isEqualTo(429);
                    assertThat(ex.getHeaders().getFirst("Retry-After")).isEqualTo("40");
                });

        limiter.acquire("sms", "011", 2, MINUTE);
        limiter.acquire("login", "010", 2, MINUTE);

        // Rejected attempts do not make it longer.
        nanos.addAndGet(Duration.ofSeconds(40).toNanos());
        limiter.acquire("sms", "010", 2, MINUTE);
    }

    @Test
    void keysAreHashedAndBelongToTheApplication() {
        List<String> keys = new ArrayList<>();
        RateLimitStore store = (key, per) -> {
            keys.add(key);
            return new RateLimitStore.Usage(1, per);
        };
        limiter(store, "shop").acquire("sms", "010-1234", 1, MINUTE);
        limiter(store, "bank").acquire("sms", "010-1234", 1, MINUTE);

        assertThat(keys).doesNotHaveDuplicates().allMatch(key -> !key.contains("1234"));
        assertThat(keys.get(0)).startsWith("web-kit:rate-limit:shop:");
    }

    @Test
    void brokenStoreLetsRequestsThrough(CapturedOutput output) {
        RateLimiter limiter = limiter((key, per) -> {
            throw new IllegalStateException("store is down");
        }, "");
        assertThatCode(() -> limiter.acquire("sms", "010", 1, MINUTE)).doesNotThrowAnyException();
        assertThat(output).contains("Could not check the rate limit of sms").contains("store is down");
    }

    @Test
    void mistakesAreNotIgnored() {
        assertThatThrownBy(() -> limiter(null, "").acquire("sms", "010", 1, MINUTE))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("needs a store");
        RateLimiter limiter = limiter(new MemoryRateLimitStore(nanos::get), "");
        assertThatThrownBy(() -> limiter.acquire("sms", "010", 0, MINUTE)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> limiter.acquire("sms", "010", 1, Duration.ofMillis(60)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void memoryForgetsOldCounters() {
        MemoryRateLimitStore store = new MemoryRateLimitStore(nanos::get);
        for (int i = 0; i < 100; i++) {
            store.add("k" + i, MINUTE);
        }
        nanos.addAndGet(MINUTE.toNanos());
        store.add("new", MINUTE);
        assertThat(store.size()).isEqualTo(1);
    }
}
