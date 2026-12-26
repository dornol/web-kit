package io.github.dornol.webkit.mvc.logging;

import io.github.dornol.webkit.mvc.internal.CompletionFilter;
import io.github.dornol.webkit.web.internal.RequestLog;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.Ordered;

/** Logs one line when a request is finished. */
final class RequestLoggingFilter extends CompletionFilter {

    /** Inside the trace id filter and outside Spring Security, so that rejected requests are logged, too. */
    static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 20;

    /** Set by {@link UserNameInterceptor}. */
    static final String USER_ATTRIBUTE = RequestLoggingFilter.class.getName() + ".USER";

    private final RequestLog log;

    RequestLoggingFilter(RequestLog log) {
        this.log = log;
    }

    @Override
    protected @Nullable Completion start(HttpServletRequest started) {
        RequestLog.Entry entry = log.start(started.getMethod(), started.getRequestURI(),
                started.getRequestURI().substring(started.getContextPath().length()), started.getQueryString());
        return entry == null ? null : (request, response) -> log.write(entry, response.getStatus(),
                request.getAttribute(USER_ATTRIBUTE), request.getAttribute(CODE_ATTRIBUTE),
                request.getAttribute(TRACE_ID_ATTRIBUTE));
    }
}
