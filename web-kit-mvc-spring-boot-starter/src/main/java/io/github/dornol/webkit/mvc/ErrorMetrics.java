package io.github.dornol.webkit.mvc;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;

/** Counts error responses. Active only when Micrometer is present. */
final class ErrorMetrics {

    static final String NAME = "web-kit.errors";

    private final ObjectProvider<MeterRegistry> registry;

    ErrorMetrics(ObjectProvider<MeterRegistry> registry) {
        this.registry = registry;
    }

    void count(int status, String code) {
        MeterRegistry target = registry.getIfAvailable();
        if (target != null) {
            target.counter(NAME, "code", code, "status", Integer.toString(status)).increment();
        }
    }
}
