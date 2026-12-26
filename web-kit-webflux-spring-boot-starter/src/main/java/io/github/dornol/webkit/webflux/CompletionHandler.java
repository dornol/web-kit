package io.github.dornol.webkit.webflux;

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
 * Is told when a request is finished. Exceptions are answered outside all filters, so the final result is only known
 * outside the web handler. The filter only tells it which exchange belongs to the request.
 */
abstract class CompletionHandler implements HttpHandlerDecoratorFactory, WebFilter, Ordered {

    /** What to do at the end of a request. */
    @FunctionalInterface
    interface Completion {

        /**
         * The status is {@code null} if the client did not wait for it. The exchange is {@code null} if the request
         * was rejected before the filters.
         */
        void finish(@Nullable Integer status, @Nullable ServerWebExchange exchange);
    }

    /** Returns what to do at the end, or {@code null} for nothing. */
    abstract @Nullable Completion start(ServerHttpRequest request);

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public HttpHandler apply(HttpHandler handler) {
        return (request, response) -> Mono.defer(() -> {
            Completion completion = start(request);
            if (completion == null) {
                return handler.handle(request, response);
            }
            Holder holder = new Holder();
            return handler.handle(request, response)
                    .contextWrite(context -> context.put(this, holder))
                    .doFinally(signal -> {
                        HttpStatusCode status = response.getStatusCode();
                        int value = status != null ? status.value() : 200;
                        completion.finish(signal == SignalType.CANCEL ? null : value, holder.exchange);
                    });
        });
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return Mono.deferContextual(context -> {
            context.<Holder>getOrEmpty(this).ifPresent(holder -> holder.exchange = exchange);
            return chain.filter(exchange);
        });
    }

    private static final class Holder {

        private volatile @Nullable ServerWebExchange exchange;
    }
}
