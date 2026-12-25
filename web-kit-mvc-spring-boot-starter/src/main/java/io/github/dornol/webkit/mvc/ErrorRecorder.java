package io.github.dornol.webkit.mvc;

import io.github.dornol.webkit.web.ErrorReport;
import io.github.dornol.webkit.web.internal.ErrorReports;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;

/** Is told about every error response web-kit creates, and passes each request on only once. */
final class ErrorRecorder {

    /** Holds the code of the error response. Marks the request as recorded, too. */
    static final String CODE_ATTRIBUTE = "io.github.dornol.webkit.code";

    private final ErrorReports reports;

    ErrorRecorder(ErrorReports reports) {
        this.reports = reports;
    }

    void record(HttpServletRequest request, int status, String code, @Nullable Throwable exception) {
        // The same request may fail in Spring MVC and then once more in the error dispatch.
        if (status < 400 || request.getAttribute(CODE_ATTRIBUTE) != null) {
            return;
        }
        request.setAttribute(CODE_ATTRIBUTE, code);
        reports.add(new ErrorReport(status, code, exception, request.getMethod(),
                RequestProblems.requestUri(request), RequestProblems.traceId(request)));
    }
}
