package io.github.dornol.webkit.web.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class AlertThrottleTest {

    private final List<String> sent = new CopyOnWriteArrayList<>();

    private AlertThrottle<String> throttle(Duration interval) {
        return new AlertThrottle<>(interval, (report, count) -> sent.add(report + " x" + count));
    }

    @Test
    void passesEverythingOnWithoutInterval() {
        try (var throttle = throttle(Duration.ZERO)) {
            throttle.add("k", "a");
            throttle.add("k", "b");
        }
        assertThat(sent).containsExactly("a x1", "b x1");
    }

    @Test
    void sendsTheFirstAtOnceAndTheOthersTogether() {
        try (var throttle = throttle(Duration.ofMillis(300))) {
            throttle.add("k", "first");
            assertThat(sent).containsExactly("first x1");
            IntStream.range(0, 1000).parallel().forEach(i -> throttle.add("k", "more"));
            throttle.add("k", "last");
            throttle.add("other", "other");
            assertThat(sent).containsExactly("first x1", "other x1");

            await().atMost(Duration.ofSeconds(5)).until(() -> sent.size() == 3);
            assertThat(sent).endsWith("last x1001");
        }
    }

    @Test
    void countsEveryIntervalFromTheStart() {
        try (var throttle = throttle(Duration.ofMillis(500))) {
            throttle.add("k", "a");
            throttle.add("k", "b");
            throttle.add("k", "c");
            await().atMost(Duration.ofSeconds(5)).until(() -> sent.size() == 2);
            throttle.add("k", "d");
            await().atMost(Duration.ofSeconds(5)).until(() -> sent.size() == 3);
            assertThat(sent).containsExactly("a x1", "c x2", "d x1");
        }
    }

    @Test
    void startsAgainAfterAQuietInterval() throws Exception {
        try (var throttle = throttle(Duration.ofMillis(100))) {
            throttle.add("k", "a");
            throttle.add("k", "b");
            // One interval until "b" is sent, and another one without errors.
            await().atMost(Duration.ofSeconds(5)).until(() -> sent.size() == 2);
            Thread.sleep(400);
            throttle.add("k", "c");
            assertThat(sent).containsExactly("a x1", "b x1", "c x1");
        }
    }

    @Test
    void doesNotLoseErrorsWhileShuttingDown() {
        var throttle = throttle(Duration.ofMinutes(1));
        throttle.close();
        throttle.add("k", "a");
        throttle.add("k", "b");
        assertThat(sent).containsExactly("a x1", "b x1");
    }

    @Test
    void readsTheInterval() {
        assertThat(AlertThrottle.interval(new MockEnvironment())).isZero();
        assertThat(AlertThrottle.interval(new MockEnvironment().withProperty("web-kit.error-reports.interval", "1m")))
                .isEqualTo(Duration.ofMinutes(1));
        assertThatThrownBy(() -> throttle(Duration.ofSeconds(-1)))
                .hasMessageContaining("web-kit.error-reports.interval");
    }

    @Test
    void originIsTheRootCauseAndItsPlace() {
        String origin = AlertThrottle.origin(new RuntimeException("request 1", failInJdk("a")));
        assertThat(origin).startsWith("java.lang.NumberFormatException " + getClass().getName() + ".failInJdk(");
        assertThat(AlertThrottle.origin(new IllegalStateException("request 2", failInJdk("b")))).isEqualTo(origin);
        assertThat(AlertThrottle.origin(new NumberFormatException())).isNotEqualTo(origin);
        assertThat(AlertThrottle.origin(null)).isEmpty();
    }

    private static Exception failInJdk(String text) {
        try {
            Integer.parseInt(text);
            throw new AssertionError();
        }
        catch (NumberFormatException ex) {
            return ex;
        }
    }
}
