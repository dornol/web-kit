package io.github.dornol.webkit.web.internal;

import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.Level;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/** Writes the line for a request. */
public final class RequestLog {

    private static final Pattern LINE_BREAKS = Pattern.compile("[\\p{Cntrl}\\u0085\\u2028\\u2029]");

    private static final Logger log = LoggerFactory.getLogger(RequestLog.class);

    private final List<PathPattern> excludedPaths;
    private final Duration slowThreshold;
    private final @Nullable QueryMasker queryMasker;

    public RequestLog(RequestLoggingProperties properties) {
        this.excludedPaths = properties.excludePaths().stream().map(PathPatternParser.defaultInstance::parse).toList();
        this.slowThreshold = properties.slowThreshold();
        this.queryMasker = properties.includeQuery() ? new QueryMasker(properties.maskedParams()) : null;
    }

    /** Starts the time for a request, or returns {@code null} if it is not logged. */
    public @Nullable Entry start(String method, String path, String pathInApplication, @Nullable String query) {
        if (isExcluded(pathInApplication)) {
            return null;
        }
        String target = queryMasker != null && query != null ? path + "?" + queryMasker.mask(query) : path;
        return new Entry(clean(method), clean(target), System.nanoTime());
    }

    private boolean isExcluded(String path) {
        try {
            PathContainer container = PathContainer.parsePath(path);
            return excludedPaths.stream().anyMatch(pattern -> pattern.matches(container));
        }
        catch (IllegalArgumentException ex) {
            // Not decodable, so it cannot be one of the excluded paths.
            return false;
        }
    }

    /** Writes the line, but only once per entry. The status is {@code null} if the client did not wait for it. */
    public void write(Entry entry, @Nullable Integer status, @Nullable Object user, @Nullable Object code,
            @Nullable Object traceId) {
        if (!entry.markWritten()) {
            return;
        }
        Duration duration = Duration.ofNanos(System.nanoTime() - entry.start);
        String result = status != null ? status.toString() : "cancelled";
        StringBuilder message = new StringBuilder(entry.method).append(' ').append(entry.target).append(' ')
                .append(result).append(' ').append(duration.toMillis()).append("ms");
        LoggingEventBuilder event = log.atLevel(duration.compareTo(slowThreshold) > 0 ? Level.WARN : Level.INFO)
                .addKeyValue("method", entry.method).addKeyValue("path", entry.target)
                .addKeyValue("status", status != null ? status : result)
                .addKeyValue("durationMs", duration.toMillis());
        if (user instanceof String text) {
            message.append(" user=").append(clean(text));
            event = event.addKeyValue("user", clean(text));
        }
        if (code instanceof String text) {
            message.append(" code=").append(clean(text));
            event = event.addKeyValue("code", clean(text));
        }
        LoggingEventBuilder complete = event;
        withTraceId(traceId, () -> complete.log(message.toString()));
    }

    /** The end of a request is often outside its trace, so that the MDC has no id or a wrong one. */
    public static void withTraceId(@Nullable Object traceId, Runnable action) {
        String previous = MDC.get(Problems.TRACE_ID);
        if (!(traceId instanceof String id) || id.equals(previous)) {
            action.run();
            return;
        }
        MDC.put(Problems.TRACE_ID, id);
        try {
            action.run();
        }
        finally {
            if (previous != null) {
                MDC.put(Problems.TRACE_ID, previous);
            }
            else {
                MDC.remove(Problems.TRACE_ID);
            }
        }
    }

    /** Keeps clients from faking log lines. */
    private static String clean(String value) {
        return LINE_BREAKS.matcher(value).replaceAll("_");
    }

    /** A request that is not finished yet. */
    public static final class Entry {

        private final String method;
        private final String target;
        private final long start;
        private boolean written;

        private Entry(String method, String target, long start) {
            this.method = method;
            this.target = target;
            this.start = start;
        }

        private synchronized boolean markWritten() {
            boolean first = !written;
            written = true;
            return first;
        }
    }
}
