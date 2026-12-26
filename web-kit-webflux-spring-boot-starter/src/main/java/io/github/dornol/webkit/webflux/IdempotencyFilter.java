package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.internal.IdempotencyGuard;
import io.github.dornol.webkit.web.internal.SecurityFilterExceptions;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.server.WebHandler;
import org.springframework.web.server.handler.ExceptionHandlingWebHandler;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.util.context.Context;

/**
 * Stores the response of an {@link Idempotent} method before the client gets it. It is the last filter, so that it
 * only sees what the controller has written.
 */
final class IdempotencyFilter implements WebFilter, Ordered {

    private final IdempotencyGuard guard;
    private final ObjectProvider<WebExceptionHandler> exceptionHandlers;
    private final @Nullable SecurityFilterExceptions securityExceptions;

    IdempotencyFilter(IdempotencyGuard guard, ObjectProvider<WebExceptionHandler> exceptionHandlers,
            @Nullable SecurityFilterExceptions securityExceptions) {
        this.guard = guard;
        this.exceptionHandlers = exceptionHandlers;
        this.securityExceptions = securityExceptions;
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (exchange.getRequest().getHeaders().getFirst(IdempotencyGuard.HEADER) == null) {
            return chain.filter(exchange);
        }
        IdempotentExchange idempotent = new IdempotentExchange(exchange, guard);
        return finishDespiteCancellation(idempotent, process(idempotent, chain));
    }

    /**
     * Exceptions are usually answered outside all filters. Those of a claimed request are answered here, so that the
     * response can be stored.
     */
    private Mono<Void> process(IdempotentExchange exchange, WebFilterChain chain) {
        AtomicReference<@Nullable Throwable> notHandledHere = new AtomicReference<>();
        WebHandler handler = target -> chain.filter(target).onErrorResume(
                ex -> !exchange.isClaimed() || isForSecurity(ex),
                ex -> {
                    notHandledHere.set(ex);
                    return Mono.empty();
                });
        return new ExceptionHandlingWebHandler(handler, exceptionHandlers.orderedStream().toList()).handle(exchange)
                .then(Mono.defer(() -> {
                    Throwable ex = notHandledHere.get();
                    return ex != null ? Mono.error(ex) : exchange.finish(new byte[0]);
                }))
                .onErrorResume(ex -> exchange.release().then(Mono.error(ex)));
    }

    private boolean isForSecurity(Throwable ex) {
        return securityExceptions != null && ex instanceof Exception exception
                && securityExceptions.contains(exception);
    }

    /**
     * A client that goes away cancels its request, and the work would stop somewhere in the middle. The client will
     * repeat the request, so finish the work and keep the response for it.
     */
    private static Mono<Void> finishDespiteCancellation(IdempotentExchange exchange, Mono<Void> work) {
        return Mono.create(sink -> {
            Cancellation cancellation = new Cancellation();
            Disposable running = work.subscribe(null, ex -> {
                // Nobody is left to tell, and the error has been logged where it was answered.
                if (!cancellation.requested) {
                    sink.error(ex);
                }
            }, sink::success, Context.of(sink.contextView()));
            sink.onCancel(() -> {
                cancellation.requested = true;
                if (!exchange.isClaiming()) {
                    running.dispose();
                }
            });
        });
    }

    private static final class Cancellation {

        private volatile boolean requested;
    }
}
