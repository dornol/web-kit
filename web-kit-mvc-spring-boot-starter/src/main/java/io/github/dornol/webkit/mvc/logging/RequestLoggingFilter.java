package io.github.dornol.webkit.mvc.logging;

import io.github.dornol.webkit.web.internal.RequestLog;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Logs one line when a request is finished: after the asynchronous part, and after the error dispatch, which decides
 * the status and the code of errors outside Spring MVC.
 */
final class RequestLoggingFilter extends OncePerRequestFilter {

    /** Inside the trace id filter and outside Spring Security, so that rejected requests are logged, too. */
    static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 20;

    /** Set by {@link UserNameInterceptor}. */
    static final String USER_ATTRIBUTE = RequestLoggingFilter.class.getName() + ".USER";

    /** Set by the error handling and the trace id filter of web-kit, which this package does not depend on. */
    private static final String CODE_ATTRIBUTE = "io.github.dornol.webkit.code";
    private static final String TRACE_ID_ATTRIBUTE = "io.github.dornol.webkit.traceId";

    private static final String ENTRY_ATTRIBUTE = RequestLoggingFilter.class.getName() + ".ENTRY";

    private final RequestLog log;

    RequestLoggingFilter(RequestLog log) {
        this.log = log;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getDispatcherType() == DispatcherType.ERROR) {
            finishErrorDispatch(request, response, chain);
            return;
        }
        RequestLog.Entry entry = log.start(request.getMethod(), request.getRequestURI(),
                request.getRequestURI().substring(request.getContextPath().length()), request.getQueryString());
        if (entry == null) {
            chain.doFilter(request, response);
            return;
        }
        request.setAttribute(ENTRY_ATTRIBUTE, entry);
        SendErrorDetector detector = new SendErrorDetector(response);
        boolean completed = false;
        try {
            chain.doFilter(request, detector);
            completed = true;
        }
        finally {
            if (request.isAsyncStarted()) {
                request.getAsyncContext().addListener(new CompletionListener(entry, request, response));
            }
            // Tomcat reports a response as committed after sendError, so that has to be ruled out first.
            else if (!detector.sendErrorCalled && (completed || response.isCommitted())) {
                write(entry, request, response.getStatus());
            }
            // Otherwise the container dispatches to the error page next.
        }
    }

    private void finishErrorDispatch(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        }
        finally {
            if (request.getAttribute(ENTRY_ATTRIBUTE) instanceof RequestLog.Entry entry && !request.isAsyncStarted()) {
                write(entry, request, response.getStatus());
            }
        }
    }

    private void write(RequestLog.Entry entry, HttpServletRequest request, int status) {
        log.write(entry, status, request.getAttribute(USER_ATTRIBUTE), request.getAttribute(CODE_ATTRIBUTE),
                request.getAttribute(TRACE_ID_ATTRIBUTE));
    }

    private static final class SendErrorDetector extends HttpServletResponseWrapper {

        private boolean sendErrorCalled;

        SendErrorDetector(HttpServletResponse response) {
            super(response);
        }

        @Override
        public void sendError(int status) throws IOException {
            super.sendError(status);
            sendErrorCalled = true;
        }

        @Override
        public void sendError(int status, String message) throws IOException {
            super.sendError(status, message);
            sendErrorCalled = true;
        }
    }

    private final class CompletionListener implements AsyncListener {

        private final RequestLog.Entry entry;
        private final HttpServletRequest request;
        private final HttpServletResponse response;

        CompletionListener(RequestLog.Entry entry, HttpServletRequest request, HttpServletResponse response) {
            this.entry = entry;
            this.request = request;
            this.response = response;
        }

        @Override
        public void onComplete(AsyncEvent event) {
            write(entry, request, response.getStatus());
        }

        @Override
        public void onStartAsync(AsyncEvent event) {
            // Starting again drops the listeners.
            event.getAsyncContext().addListener(this);
        }

        @Override
        public void onTimeout(AsyncEvent event) {
        }

        @Override
        public void onError(AsyncEvent event) {
        }
    }
}
