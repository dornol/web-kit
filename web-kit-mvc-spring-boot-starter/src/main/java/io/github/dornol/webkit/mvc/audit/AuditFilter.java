package io.github.dornol.webkit.mvc.audit;

import io.github.dornol.webkit.mvc.internal.CompletionFilter;
import io.github.dornol.webkit.web.audit.AuditRecord;
import io.github.dornol.webkit.web.internal.AuditLog;
import io.github.dornol.webkit.web.internal.IdempotencyGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/** Writes the record when the request is finished, because only then the status is known. */
final class AuditFilter extends CompletionFilter {

    /** Inside the filter for forwarded headers and the one for the log, and outside Spring Security. */
    static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 21;

    private static final String CALL_ATTRIBUTE = AuditFilter.class.getName() + ".CALL";

    private final AuditLog log;

    AuditFilter(AuditLog log) {
        this.log = log;
    }

    @Override
    protected Completion start(HttpServletRequest started) {
        Instant time = Instant.now();
        return (request, response) -> {
            if (request.getAttribute(CALL_ATTRIBUTE) instanceof Call call) {
                finish(time, call, request, response);
            }
        };
    }

    private void finish(Instant time, Call call, HttpServletRequest request, HttpServletResponse response) {
        // Only repeats the response of a request that has its own record.
        if (response.getHeader(IdempotencyGuard.REPLAYED_HEADER) != null) {
            return;
        }
        log.write(new AuditRecord(time, call.action, call.user, call.address, request.getMethod(), call.path,
                call.pathVariables, response.getStatus(), text(request.getAttribute(CODE_ATTRIBUTE)),
                text(request.getAttribute(TRACE_ID_ATTRIBUTE))));
    }

    private static @Nullable String text(@Nullable Object attribute) {
        return attribute instanceof String text ? text : null;
    }

    private record Call(String action, @Nullable String user, @Nullable String address, String path,
            Map<String, String> pathVariables) {
    }

    /** Keeps what the filter cannot see, or what an error dispatch replaces. */
    static final class Interceptor implements HandlerInterceptor {

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
            String action = AuditLog.action(handler);
            // An asynchronous result comes by here a second time.
            if (action != null && request.getAttribute(CALL_ATTRIBUTE) == null) {
                request.setAttribute(CALL_ATTRIBUTE, new Call(action, request.getRemoteUser(),
                        request.getRemoteAddr(), request.getRequestURI(), AuditLog.pathVariables(
                                request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE))));
            }
            return true;
        }
    }
}
