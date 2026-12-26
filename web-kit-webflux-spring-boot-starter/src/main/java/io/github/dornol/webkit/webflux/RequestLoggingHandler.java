package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.internal.RequestLog;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.server.reactive.ServerHttpRequest;

/** Logs one line per request with its final result. */
final class RequestLoggingHandler extends CompletionHandler {

    private final RequestLog log;

    RequestLoggingHandler(RequestLog log) {
        this.log = log;
    }

    @Override
    @Nullable Completion start(ServerHttpRequest request) {
        RequestLog.Entry entry = log.start(request.getMethod().name(), request.getPath().value(),
                request.getPath().pathWithinApplication().value(), request.getURI().getRawQuery());
        return entry == null ? null : (status, exchange) -> {
            Map<String, Object> attributes = exchange != null ? exchange.getAttributes() : Map.of();
            log.write(entry, status, attributes.get(Exchanges.USER_ATTRIBUTE),
                    attributes.get(Exchanges.CODE_ATTRIBUTE), attributes.get(Exchanges.TRACE_ID_ATTRIBUTE));
        };
    }
}
