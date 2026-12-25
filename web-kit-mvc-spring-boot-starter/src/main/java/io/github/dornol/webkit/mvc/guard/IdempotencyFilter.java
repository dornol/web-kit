package io.github.dornol.webkit.mvc.guard;

import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.internal.IdempotencyGuard;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Stores the response of an {@link Idempotent} method before the client gets it. It is the last filter, so that it
 * only sees what Spring MVC has written.
 */
final class IdempotencyFilter extends OncePerRequestFilter {

    static final String EXCHANGE_ATTRIBUTE = IdempotentExchange.class.getName();

    private final IdempotencyGuard guard;

    IdempotencyFilter(IdempotencyGuard guard) {
        this.guard = guard;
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
        else if (request.getHeader(IdempotencyGuard.HEADER) != null) {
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
                guard.release(exchange.claim());
                exchange.finished();
            }
        }
        IdempotencyGuard.Claim claim = exchange.claim();
        if (claim == null || request.isAsyncStarted()) {
            return;
        }
        exchange.finished();
        if (exchange.isStorable()) {
            guard.save(claim, exchange.toStoredResponse(claim.fingerprint()));
        }
        else {
            guard.release(claim);
        }
        exchange.sendResponse();
    }
}
