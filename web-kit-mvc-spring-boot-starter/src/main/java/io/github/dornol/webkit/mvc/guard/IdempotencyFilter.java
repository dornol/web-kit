package io.github.dornol.webkit.mvc.guard;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Stores the response of an {@link Idempotent} method before the client gets it. It is the last filter, so that it
 * only sees what Spring MVC has written.
 */
final class IdempotencyFilter extends OncePerRequestFilter {

    static final String HEADER = "Idempotency-Key";
    static final String EXCHANGE_ATTRIBUTE = IdempotentExchange.class.getName();

    private static final Logger log = LoggerFactory.getLogger(IdempotencyFilter.class);

    private final ObjectProvider<IdempotencyStore> store;
    private final Duration ttl;

    IdempotencyFilter(ObjectProvider<IdempotencyStore> store, IdempotencyProperties properties) {
        this.store = store;
        this.ttl = properties.ttl();
    }

    /** Asynchronous results are written in another dispatch. */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        IdempotentExchange exchange = (IdempotentExchange) request.getAttribute(EXCHANGE_ATTRIBUTE);
        if (exchange != null) {
            // An asynchronous dispatch already has the wrappers.
            process(exchange, request, response, chain);
        }
        else if (request.getHeader(HEADER) != null) {
            exchange = new IdempotentExchange(request, response);
            request.setAttribute(EXCHANGE_ATTRIBUTE, exchange);
            process(exchange, exchange.request(), exchange.response(), chain);
        }
        else {
            chain.doFilter(request, response);
        }
    }

    private void process(IdempotentExchange exchange, HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        boolean completed = false;
        try {
            chain.doFilter(request, response);
            completed = true;
        }
        finally {
            if (!completed && exchange.claim() != null) {
                release(exchange.claim());
                exchange.finished();
            }
        }
        IdempotentExchange.Claim claim = exchange.claim();
        if (claim == null || request.isAsyncStarted()) {
            return;
        }
        exchange.finished();
        if (exchange.isStorable()) {
            save(claim, exchange.toStoredResponse(claim.fingerprint()));
        }
        else {
            release(claim);
        }
        exchange.sendResponse();
    }

    /** The work is done, so the client gets the response even if it cannot be stored. */
    private void save(IdempotentExchange.Claim claim, StoredResponse response) {
        try {
            if (!store.getObject().replace(claim.key(), claim.mark(), response.encode(), ttl)) {
                log.warn("A request took longer than web-kit.guard.idempotency.in-progress-ttl, "
                        + "so a repeated one may have been processed again");
            }
        }
        catch (RuntimeException ex) {
            log.error("Could not store the response of an idempotent request. A repeated request is rejected until "
                    + "web-kit.guard.idempotency.in-progress-ttl is over, and processed again after that", ex);
        }
    }

    private void release(IdempotentExchange.@Nullable Claim claim) {
        if (claim == null) {
            return;
        }
        try {
            store.getObject().remove(claim.key(), claim.mark());
        }
        catch (RuntimeException ex) {
            log.warn("Could not release an idempotency key. Repeated requests are rejected until "
                    + "web-kit.guard.idempotency.in-progress-ttl is over", ex);
        }
    }
}
