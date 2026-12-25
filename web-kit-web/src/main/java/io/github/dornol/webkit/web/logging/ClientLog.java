package io.github.dornol.webkit.web.logging;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.http.HttpMethod;

/**
 * Writes the line for a call to another server. The query string is left out, because it often contains API keys. The
 * duration ends when the headers of the response have arrived.
 */
final class ClientLog {

    private static final Logger log = LoggerFactory.getLogger(ClientLog.class);

    private final Duration slowThreshold;
    private final List<String> excludedHosts;

    ClientLog(ClientLoggingProperties properties) {
        this.slowThreshold = properties.slowThreshold();
        this.excludedHosts = properties.excludeHosts();
    }

    boolean isExcluded(URI uri) {
        String host = uri.getHost();
        return host != null && excludedHosts.stream().anyMatch(host::equalsIgnoreCase);
    }

    /** The call was cancelled if there is neither a status nor a failure, for example by a timeout around it. */
    void write(HttpMethod method, URI uri, long start, @Nullable Integer status, @Nullable Throwable failure) {
        Duration duration = Duration.ofNanos(System.nanoTime() - start);
        boolean warn = failure != null || status == null || duration.compareTo(slowThreshold) > 0;
        String url = url(uri);

        LoggingEventBuilder event = log.atLevel(warn ? Level.WARN : Level.INFO)
                .addKeyValue("method", method.name()).addKeyValue("url", url)
                .addKeyValue("durationMs", duration.toMillis());
        String result;
        if (failure != null) {
            // The exception itself is logged where it is handled.
            result = "failed";
            event = event.addKeyValue("error", failure.getClass().getSimpleName());
        }
        else {
            result = status != null ? status.toString() : "cancelled";
            event = event.addKeyValue("status", status != null ? status : result);
        }
        event.log("Call " + method.name() + " " + url + " " + result + " " + duration.toMillis() + "ms"
                + (failure != null ? " error=" + failure.getClass().getSimpleName() : ""));
    }

    /** Leaves out the query and the user info. The raw path has no line breaks. */
    private static String url(URI uri) {
        String authority = uri.getRawAuthority() != null ? uri.getRawAuthority() : "";
        return uri.getScheme() + "://" + authority.substring(authority.lastIndexOf('@') + 1) + uri.getRawPath();
    }
}
