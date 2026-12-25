package io.github.dornol.webkit.web.internal;

import io.github.dornol.webkit.web.ErrorReport;
import io.github.dornol.webkit.web.ErrorReporter;
import java.time.Duration;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.util.DisconnectedClientHelper;

/** Passes error responses on to the metrics and the reporters. The starters call it once per request. */
public final class ErrorReports implements AutoCloseable {

    private static final Log logger = LogFactory.getLog(ErrorReports.class);

    private final ObjectProvider<ErrorReporter> reporters;
    private final @Nullable ErrorMetrics metrics;
    private final AlertThrottle<ErrorReport> throttle;

    /** The reporters are looked up when needed, so that they may depend on anything. */
    public ErrorReports(ObjectProvider<ErrorReporter> reporters, @Nullable ErrorMetrics metrics,
            Duration alertInterval) {
        this.reporters = reporters;
        this.metrics = metrics;
        this.throttle = new AlertThrottle<>(alertInterval, this::send);
    }

    public void add(ErrorReport report) {
        boolean serverError = report.status() >= 500;
        if (serverError && DisconnectedClientHelper.isClientDisconnectedException(report.exception())) {
            return;
        }
        if (metrics != null) {
            metrics.count(report.status(), report.code());
        }
        if (serverError) {
            throttle.add(report.code() + " " + AlertThrottle.origin(report.exception()), report);
        }
    }

    private void send(ErrorReport last, int count) {
        ErrorReport report = count == 1 ? last : new ErrorReport(last.status(), last.code(), last.exception(),
                last.method(), last.path(), last.traceId(), count);
        reporters.orderedStream().forEach(reporter -> report(reporter, report));
    }

    @Override
    public void close() {
        throttle.close();
    }

    private static void report(ErrorReporter reporter, ErrorReport report) {
        try {
            reporter.report(report);
        }
        catch (RuntimeException ex) {
            logger.warn("ErrorReporter " + reporter.getClass().getName() + " failed", ex);
        }
    }
}
