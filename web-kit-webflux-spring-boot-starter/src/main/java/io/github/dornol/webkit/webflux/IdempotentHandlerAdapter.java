package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.internal.IdempotencyGuard;
import io.github.dornol.webkit.web.internal.StoredResponse;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.reactive.HandlerAdapter;
import org.springframework.web.reactive.HandlerResult;
import org.springframework.web.reactive.result.method.annotation.RequestMappingHandlerAdapter;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Decides whether a request for an {@link Idempotent} method is processed, answered from the store or rejected.
 * WebFlux has no interceptors, so this stands in front of the adapter that calls the controllers.
 */
final class IdempotentHandlerAdapter implements HandlerAdapter, Ordered {

    private final IdempotencyGuard guard;
    private final RequestFingerprint fingerprint;
    private final ObjectProvider<RequestMappingHandlerAdapter> delegate;

    IdempotentHandlerAdapter(IdempotencyGuard guard, RequestFingerprint fingerprint,
            ObjectProvider<RequestMappingHandlerAdapter> delegate) {
        this.guard = guard;
        this.fingerprint = fingerprint;
        this.delegate = delegate;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }

    @Override
    public boolean supports(Object handler) {
        return handler instanceof HandlerMethod method && method.hasMethodAnnotation(Idempotent.class);
    }

    @Override
    public Mono<HandlerResult> handle(ServerWebExchange exchange, Object handler) {
        return Mono.defer(() -> {
            String clientKey = Exchanges.withLocale(exchange, () -> IdempotencyGuard.checkKey(
                    exchange.getRequest().getHeaders().getFirst(IdempotencyGuard.HEADER)));
            if (!(exchange.getAttribute(IdempotentExchange.ATTRIBUTE) instanceof IdempotentExchange idempotent)) {
                throw new IllegalStateException("@Idempotent needs the IdempotencyFilter of web-kit");
            }
            return fingerprint.of(idempotent)
                    .flatMap(hash -> decide(idempotent, clientKey, hash))
                    .flatMap(decision -> {
                        if (decision.stored() != null) {
                            return replay(decision.stored(), idempotent.getResponse()).then(Mono.empty());
                        }
                        idempotent.start(Objects.requireNonNull(decision.claim()));
                        return delegate.getObject().handle(exchange, handler);
                    });
        });
    }

    private Mono<IdempotencyGuard.Decision> decide(IdempotentExchange exchange, String clientKey, String hash) {
        ServerHttpRequest request = exchange.getRequest();
        return exchange.getPrincipal().map(user -> Optional.of(user.getName())).defaultIfEmpty(Optional.empty())
                .flatMap(user -> Mono.fromCallable(() -> {
                    exchange.claiming();
                    return Exchanges.withLocale(exchange, () -> guard.decide(user.orElse(null),
                            request.getMethod().name(), request.getPath().value(), clientKey, hash));
                }).subscribeOn(Schedulers.boundedElastic()));
    }

    private static Mono<Void> replay(StoredResponse stored, ServerHttpResponse response) {
        response.setStatusCode(HttpStatusCode.valueOf(stored.status()));
        stored.headers().forEach(header -> response.getHeaders().add(header.name(), header.value()));
        response.getHeaders().set(IdempotencyGuard.REPLAYED_HEADER, "true");
        if (stored.body().length == 0) {
            return response.setComplete();
        }
        response.getHeaders().setContentLength(stored.body().length);
        return response.writeWith(Mono.fromSupplier(() -> response.bufferFactory().wrap(stored.body())));
    }
}
