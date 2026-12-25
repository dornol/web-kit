package io.github.dornol.webkit.mvc;

import io.github.dornol.webkit.web.internal.Problems;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/** Copies the trace id that tracing put into the MDC to a response header. It never creates one. */
final class TraceIdFilter extends OncePerRequestFilter {

    /** Inside the observation filter of Boot (highest + 1), which opens the trace, and outside Spring Security. */
    static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 10;

    /** Keeps the trace id for the error dispatch, which runs outside the original trace. */
    static final String TRACE_ID_ATTRIBUTE = "io.github.dornol.webkit.traceId";

    private final String headerName;

    TraceIdFilter(String headerName) {
        this.headerName = headerName;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = MDC.get(Problems.TRACE_ID);
        if (StringUtils.hasLength(traceId)) {
            // Set before the chain runs, because the response may be committed afterwards.
            response.setHeader(headerName, traceId);
            request.setAttribute(TRACE_ID_ATTRIBUTE, traceId);
        }
        chain.doFilter(request, response);
    }
}
