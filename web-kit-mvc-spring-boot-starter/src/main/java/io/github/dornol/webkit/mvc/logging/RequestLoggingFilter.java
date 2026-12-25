package io.github.dornol.webkit.mvc.logging;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.Level;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.core.Ordered;
import org.springframework.http.server.PathContainer;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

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
    private static final String TRACE_ID = "traceId";

    private static final String ENTRY_ATTRIBUTE = RequestLoggingFilter.class.getName() + ".ENTRY";

    private static final Pattern LINE_BREAKS = Pattern.compile("[\\p{Cntrl}\\u0085\\u2028\\u2029]");

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

    private final List<PathPattern> excludedPaths;
    private final Duration slowThreshold;
    private final @Nullable QueryMasker queryMasker;

    RequestLoggingFilter(RequestLoggingProperties properties) {
        this.excludedPaths = properties.excludePaths().stream().map(PathPatternParser.defaultInstance::parse).toList();
        this.slowThreshold = properties.slowThreshold();
        this.queryMasker = properties.includeQuery() ? new QueryMasker(properties.maskedParams()) : null;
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
        if (isExcluded(request)) {
            chain.doFilter(request, response);
            return;
        }
        Entry entry = new Entry(request.getMethod(), request.getRequestURI(), query(request), System.nanoTime());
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
            if (request.getAttribute(ENTRY_ATTRIBUTE) instanceof Entry entry && !request.isAsyncStarted()) {
                write(entry, request, response.getStatus());
            }
        }
    }

    private boolean isExcluded(HttpServletRequest request) {
        try {
            PathContainer path = PathContainer.parsePath(
                    request.getRequestURI().substring(request.getContextPath().length()));
            return excludedPaths.stream().anyMatch(pattern -> pattern.matches(path));
        }
        catch (IllegalArgumentException ex) {
            // Not decodable, so it cannot be one of the excluded paths.
            return false;
        }
    }

    private @Nullable String query(HttpServletRequest request) {
        String query = request.getQueryString();
        return queryMasker != null && query != null ? queryMasker.mask(query) : null;
    }

    private void write(Entry entry, HttpServletRequest request, int status) {
        if (!entry.markWritten()) {
            return;
        }
        Duration duration = Duration.ofNanos(System.nanoTime() - entry.start);
        Level level = duration.compareTo(slowThreshold) > 0 ? Level.WARN : Level.INFO;

        StringBuilder message = new StringBuilder();
        LoggingEventBuilder event = log.atLevel(level);
        String target = entry.query != null ? entry.path + "?" + entry.query : entry.path;
        message.append(clean(entry.method)).append(' ').append(clean(target)).append(' ').append(status)
                .append(' ').append(duration.toMillis()).append("ms");
        event = event.addKeyValue("method", clean(entry.method)).addKeyValue("path", clean(target))
                .addKeyValue("status", status).addKeyValue("durationMs", duration.toMillis());
        if (request.getAttribute(USER_ATTRIBUTE) instanceof String user) {
            message.append(" user=").append(clean(user));
            event = event.addKeyValue("user", clean(user));
        }
        if (request.getAttribute(CODE_ATTRIBUTE) instanceof String code) {
            message.append(" code=").append(clean(code));
            event = event.addKeyValue("code", clean(code));
        }
        logWithTraceId(event, message.toString(), request);
    }

    /** Asynchronous completion and error dispatches run outside the trace of the request. */
    private static void logWithTraceId(LoggingEventBuilder event, String message, HttpServletRequest request) {
        String previous = MDC.get(TRACE_ID);
        if (!(request.getAttribute(TRACE_ID_ATTRIBUTE) instanceof String traceId) || traceId.equals(previous)) {
            event.log(message);
            return;
        }
        MDC.put(TRACE_ID, traceId);
        try {
            event.log(message);
        }
        finally {
            if (previous != null) {
                MDC.put(TRACE_ID, previous);
            }
            else {
                MDC.remove(TRACE_ID);
            }
        }
    }

    /** Keeps clients from faking log lines. */
    private static String clean(String value) {
        return LINE_BREAKS.matcher(value).replaceAll("_");
    }

    private static final class Entry {

        private final String method;
        private final String path;
        private final @Nullable String query;
        private final long start;
        private boolean written;

        Entry(String method, String path, @Nullable String query, long start) {
            this.method = method;
            this.path = path;
            this.query = query;
            this.start = start;
        }

        synchronized boolean markWritten() {
            boolean first = !written;
            written = true;
            return first;
        }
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

        private final Entry entry;
        private final HttpServletRequest request;
        private final HttpServletResponse response;

        CompletionListener(Entry entry, HttpServletRequest request, HttpServletResponse response) {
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
