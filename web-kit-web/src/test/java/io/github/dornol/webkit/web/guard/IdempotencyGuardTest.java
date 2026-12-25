package io.github.dornol.webkit.web.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.dornol.webkit.web.internal.IdempotencyException;
import io.github.dornol.webkit.web.internal.IdempotencyGuard;
import io.github.dornol.webkit.web.internal.IdempotencyGuard.Claim;
import io.github.dornol.webkit.web.internal.IdempotencyProperties;
import io.github.dornol.webkit.web.internal.StoredResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** What happens when a request takes longer than its key is reserved. */
@ExtendWith(OutputCaptureExtension.class)
class IdempotencyGuardTest {

    private final AtomicLong nanos = new AtomicLong();
    private final IdempotencyGuard guard = guard();

    private IdempotencyGuard guard() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("store", new MemoryIdempotencyStore(nanos::get));
        return new IdempotencyGuard(beans.getBeanProvider(IdempotencyStore.class),
                new Binder(new MapConfigurationPropertySource())
                        .bindOrCreate("web-kit.guard.idempotency", IdempotencyProperties.class), "shop");
    }

    private Claim claim() {
        Claim claim = guard.decide("kim", "POST", "/pay", "k", "same").claim();
        assertThat(claim).isNotNull();
        return claim;
    }

    private static StoredResponse response(String body) {
        return new StoredResponse("same", 200, List.of(), body.getBytes());
    }

    @Test
    void lateResultDoesNotReplaceTheOneOfTheRepeatedRequest(CapturedOutput output) {
        Claim first = claim();
        nanos.addAndGet(Duration.ofMinutes(6).toNanos());
        Claim second = claim();

        guard.save(first, response("first"));
        assertThat(output).contains("A request took longer than web-kit.guard.idempotency.in-progress-ttl");
        guard.release(first);
        assertThatThrownBy(this::claim).isInstanceOf(IdempotencyException.class).hasMessageContaining("409");

        guard.save(second, response("second"));
        StoredResponse stored = guard.decide("kim", "POST", "/pay", "k", "same").stored();
        assertThat(stored).isNotNull();
        assertThat(stored.body()).asString().isEqualTo("second");
    }
}
