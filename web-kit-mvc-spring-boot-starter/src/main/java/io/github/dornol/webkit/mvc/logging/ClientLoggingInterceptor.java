package io.github.dornol.webkit.mvc.logging;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * Logs one line per call to another server. The query string is left out, because it often contains API keys. The
 * duration ends when the headers of the response have arrived.
 */
final class ClientLoggingInterceptor implements ClientHttpRequestInterceptor {

    private static final Logger log = LoggerFactory.getLogger(ClientLoggingInterceptor.class);

    private final Duration slowThreshold;
    private final List<String> excludedHosts;

    ClientLoggingInterceptor(ClientLoggingProperties properties) {
        this.slowThreshold = properties.slowThreshold();
        this.excludedHosts = properties.excludeHosts();
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String host = request.getURI().getHost();
        if (host != null && excludedHosts.stream().anyMatch(host::equalsIgnoreCase)) {
            return execution.execute(request, body);
        }
        long start = System.nanoTime();
        try {
            ClientHttpResponse response = execution.execute(request, body);
            write(request, start, response.getStatusCode().value(), null);
            return response;
        }
        catch (IOException | RuntimeException ex) {
            write(request, start, null, ex);
            throw ex;
        }
    }

    private void write(HttpRequest request, long start, @Nullable Integer status, @Nullable Exception failure) {
        Duration duration = Duration.ofNanos(System.nanoTime() - start);
        boolean warn = failure != null || duration.compareTo(slowThreshold) > 0;
        HttpMethod method = request.getMethod();
        String url = url(request.getURI());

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
            result = String.valueOf(status);
            event = event.addKeyValue("status", status);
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
