package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.internal.RequestLog;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.HttpHandler;
import org.springframework.http.server.reactive.HttpHandlerDecoratorFactory;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

/**
 * Logs one line per request with its final result. Exceptions are answered outside all filters, so the line is written
 * outside the web handler. The filter only tells it where the attributes of the request are.
 */
final class RequestLoggingHandler implements HttpHandlerDecoratorFactory, WebFilter, Ordered {

    private final RequestLog log;

    RequestLoggingHandler(RequestLog log) {
        this.log = log;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public HttpHandler apply(HttpHandler handler) {
        return (request, response) -> Mono.defer(() -> {
            RequestLog.Entry entry = start(request);
            if (entry == null) {
                return handler.handle(request, response);
            }
            Holder holder = new Holder();
            return handler.handle(request, response)
                    .contextWrite(context -> context.put(Holder.class, holder))
                    .doFinally(signal -> {
                        HttpStatusCode status = response.getStatusCode();
                        int value = status != null ? status.value() : 200;
                        write(entry, signal == SignalType.CANCEL ? null : value, holder);
                    });
        });
    }

    private RequestLog.@Nullable Entry start(ServerHttpRequest request) {
        return log.start(request.getMethod().name(), request.getPath().value(),
                request.getPath().pathWithinApplication().value(), request.getURI().getRawQuery());
    }

    private void write(RequestLog.Entry entry, @Nullable Integer status, Holder holder) {
        Map<String, Object> attributes = holder.attributes;
        log.write(entry, status, attributes.get(Exchanges.USER_ATTRIBUTE), attributes.get(Exchanges.CODE_ATTRIBUTE),
                attributes.get(Exchanges.TRACE_ID_ATTRIBUTE));
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return Mono.deferContextual(context -> {
            context.<Holder>getOrEmpty(Holder.class).ifPresent(holder -> holder.attributes = exchange.getAttributes());
            return chain.filter(exchange);
        });
    }

    private static final class Holder {

        private volatile Map<String, Object> attributes = Map.of();
    }
}
