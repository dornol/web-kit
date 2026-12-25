package io.github.dornol.webkit.mvc;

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
 */
public record ErrorReport(int status, String code, @Nullable Throwable exception, String method, String path,
        @Nullable String traceId) {
}
