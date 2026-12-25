package io.github.dornol.webkit.web.internal;

import io.github.dornol.webkit.web.ErrorReport;
import io.github.dornol.webkit.web.ErrorReporter;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.util.DisconnectedClientHelper;

/** Passes error responses on to the metrics and the reporters. The starters call it once per request. */
public final class ErrorReports {

    private static final Log logger = LogFactory.getLog(ErrorReports.class);

    private final ObjectProvider<ErrorReporter> reporters;
    private final @Nullable ErrorMetrics metrics;

    /** The reporters are looked up when needed, so that they may depend on anything. */
    public ErrorReports(ObjectProvider<ErrorReporter> reporters, @Nullable ErrorMetrics metrics) {
        this.reporters = reporters;
        this.metrics = metrics;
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
            reporters.orderedStream().forEach(reporter -> report(reporter, report));
        }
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
