package io.github.dornol.webkit.webflux;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Answers missing permissions with a problem response.
 *
 * <p>A delegate decides the status and headers such as {@code WWW-Authenticate}; this class adds the body.
 */
public final class ProblemAccessDeniedHandler implements ServerAccessDeniedHandler {

    private final ProblemResponseWriter writer;
    private final @Nullable ServerAccessDeniedHandler delegate;

    /**
     * Creates an instance that answers 403 without a {@code WWW-Authenticate} header.
     *
     * @param writer the writer provided by web-kit
     */
    public ProblemAccessDeniedHandler(ProblemResponseWriter writer) {
        this(writer, null);
    }

    /**
     * Creates an instance that takes the status and headers from the delegate.
     *
     * @param writer the writer provided by web-kit
     * @param delegate the one to ask first, may be {@code null}
     */
    public ProblemAccessDeniedHandler(ProblemResponseWriter writer, @Nullable ServerAccessDeniedHandler delegate) {
        this.writer = writer;
        this.delegate = delegate;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, AccessDeniedException exception) {
        return Mono.defer(() -> writer.write(exchange, HttpStatus.FORBIDDEN, exception,
                target -> delegate != null ? delegate.handle(target, exception) : Mono.empty()));
    }
}
