package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.guard.RateLimit;
import io.github.dornol.webkit.web.internal.RateLimitGuard;
import java.net.InetSocketAddress;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.reactive.HandlerAdapter;
import org.springframework.web.reactive.HandlerResult;
import org.springframework.web.reactive.result.method.annotation.RequestMappingHandlerAdapter;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Counts requests for methods with {@link RateLimit}. It comes before the adapter for idempotent requests, so that a
 * rejected request does not use up its key.
 */
final class RateLimitedHandlerAdapter implements HandlerAdapter, Ordered {

    private final RateLimitGuard guard;
    private final IdempotentHandlerAdapter idempotent;
    private final ObjectProvider<RequestMappingHandlerAdapter> delegate;

    RateLimitedHandlerAdapter(RateLimitGuard guard, IdempotentHandlerAdapter idempotent,
            ObjectProvider<RequestMappingHandlerAdapter> delegate) {
        this.guard = guard;
        this.idempotent = idempotent;
        this.delegate = delegate;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public boolean supports(Object handler) {
        return handler instanceof HandlerMethod method && RateLimitGuard.isLimited(method);
    }

    @Override
    public Mono<HandlerResult> handle(ServerWebExchange exchange, Object handler) {
        String address = address(exchange.getRequest().getRemoteAddress());
        return exchange.getPrincipal().map(user -> Optional.of(user.getName())).defaultIfEmpty(Optional.empty())
                // The store blocks, so keep it away from the threads that serve the requests.
                .flatMap(user -> Mono.fromRunnable(
                                () -> guard.acquire((HandlerMethod) handler, user.orElse(null), address))
                        .subscribeOn(Schedulers.boundedElastic()))
                .then(Mono.defer(() -> idempotent.supports(handler)
                        ? idempotent.handle(exchange, handler) : delegate.getObject().handle(exchange, handler)));
    }

    /** An address from a proxy header has not been resolved. */
    private static @Nullable String address(@Nullable InetSocketAddress remote) {
        if (remote == null) {
            return null;
        }
        return remote.getAddress() != null ? remote.getAddress().getHostAddress() : remote.getHostString();
    }
}
