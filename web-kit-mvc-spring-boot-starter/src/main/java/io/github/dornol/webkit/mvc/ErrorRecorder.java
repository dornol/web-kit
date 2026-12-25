package io.github.dornol.webkit.mvc;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.util.DisconnectedClientHelper;

/** Is told about every error response web-kit creates, and passes it on to the metrics and the reporters. */
final class ErrorRecorder {

    /** Holds the code of the error response. Marks the request as recorded, too. */
    static final String CODE_ATTRIBUTE = "io.github.dornol.webkit.code";

    private static final Log logger = LogFactory.getLog(ErrorRecorder.class);

    private final ObjectProvider<ErrorReporter> reporters;
    private final @Nullable ErrorMetrics metrics;

    /** The reporters are looked up when needed, so that they may depend on anything. */
    ErrorRecorder(ObjectProvider<ErrorReporter> reporters, @Nullable ErrorMetrics metrics) {
        this.reporters = reporters;
        this.metrics = metrics;
    }

    void record(HttpServletRequest request, int status, String code, @Nullable Throwable exception) {
        // The same request may fail in Spring MVC and then once more in the error dispatch.
        if (status < 400 || request.getAttribute(CODE_ATTRIBUTE) != null) {
            return;
        }
        request.setAttribute(CODE_ATTRIBUTE, code);
        if (status >= 500 && DisconnectedClientHelper.isClientDisconnectedException(exception)) {
            return;
        }
        if (metrics != null) {
            metrics.count(status, code);
        }
        if (status >= 500) {
            ErrorReport report = new ErrorReport(status, code, exception, request.getMethod(),
                    Problems.requestUri(request), Problems.traceId(request));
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
