package io.github.dornol.webkit.mvc;

import io.github.dornol.webkit.web.internal.Problems;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

/** Takes the values of a problem from the servlet request. */
final class RequestProblems {

    private RequestProblems() {
    }

    static void complete(ProblemDetail problem, HttpStatusCode status, @Nullable HttpServletRequest request) {
        Problems.complete(problem, status, request != null ? requestUri(request) : null, traceId(request));
    }

    /** In an error dispatch the request is for {@code /error}, and the failed one is in an attribute. */
    static String requestUri(HttpServletRequest request) {
        return request.getDispatcherType() == DispatcherType.ERROR
                && request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) instanceof String uri
                ? uri : request.getRequestURI();
    }

    /**
     * Prefers the id that {@link TraceIdFilter} sent as header. In an error dispatch the MDC is empty, or has the id
     * of an unrelated trace started by the observations of Spring Security.
     */
    static @Nullable String traceId(@Nullable HttpServletRequest request) {
        if (request != null && request.getAttribute(TraceIdFilter.TRACE_ID_ATTRIBUTE) instanceof String traceId) {
            return traceId;
        }
        return MDC.get(Problems.TRACE_ID);
    }
}
