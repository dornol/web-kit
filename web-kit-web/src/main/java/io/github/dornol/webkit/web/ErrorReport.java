package io.github.dornol.webkit.web;

import org.jspecify.annotations.Nullable;

/**
 * A 5xx response and its cause. The query string is left out on purpose, because it may contain secrets.
 *
 * @param status the response status
 * @param code the {@code code} of the response
 * @param exception the exception, or {@code null} if the error came from {@code sendError}
 * @param method the request method
 * @param path the request path
 * @param traceId the trace id, or {@code null} without tracing
 * @param count how many errors this report stands for. More than 1 only with
 *     {@code web-kit.error-reports.interval}; the other values are those of the last one then
 */
public record ErrorReport(int status, String code, @Nullable Throwable exception, String method, String path,
        @Nullable String traceId, int count) {

    /**
     * Creates a report of a single error.
     *
     * @param status the response status
     * @param code the {@code code} of the response
     * @param exception the exception, or {@code null} if the error came from {@code sendError}
     * @param method the request method
     * @param path the request path
     * @param traceId the trace id, or {@code null} without tracing
     */
    public ErrorReport(int status, String code, @Nullable Throwable exception, String method, String path,
            @Nullable String traceId) {
        this(status, code, exception, method, path, traceId, 1);
    }
}
