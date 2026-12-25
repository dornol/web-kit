package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.ErrorReport;
import io.github.dornol.webkit.web.internal.ErrorReports;
import io.github.dornol.webkit.web.internal.RequestLog;
import org.springframework.web.server.ServerWebExchange;

/** Is told about every error response web-kit creates, and passes each request on only once. */
final class ErrorRecorder {

    private final ErrorReports reports;

    ErrorRecorder(ErrorReports reports) {
        this.reports = reports;
    }

    void record(ServerWebExchange exchange, int status, String code, Throwable exception) {
        if (status < 400 || exchange.getAttributes().putIfAbsent(Exchanges.CODE_ATTRIBUTE, code) != null) {
            return;
        }
        String traceId = Exchanges.traceId(exchange);
        ErrorReport report = new ErrorReport(status, code, exception, exchange.getRequest().getMethod().name(),
                Exchanges.path(exchange), traceId);
        RequestLog.withTraceId(traceId, () -> reports.add(report));
    }
}
