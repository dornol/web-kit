package io.github.dornol.webkit.web.internal;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;

/** Counts error responses. Active only when Micrometer is present. */
public final class ErrorMetrics {

    public static final String NAME = "web-kit.errors";

    private final ObjectProvider<MeterRegistry> registry;

    public ErrorMetrics(ObjectProvider<MeterRegistry> registry) {
        this.registry = registry;
    }

    public void count(int status, String code) {
        MeterRegistry target = registry.getIfAvailable();
        if (target != null) {
            target.counter(NAME, "code", code, "status", Integer.toString(status)).increment();
        }
    }
}
