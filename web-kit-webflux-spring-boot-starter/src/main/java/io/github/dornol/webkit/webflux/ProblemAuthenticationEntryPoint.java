package io.github.dornol.webkit.webflux;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Answers failed authentication with a problem response.
 *
 * <p>A delegate decides the status and headers such as {@code WWW-Authenticate}; this class adds the body. Delegates
 * that redirect, for example to a login page, are not supported.
 */
public final class ProblemAuthenticationEntryPoint implements ServerAuthenticationEntryPoint {

    private final ProblemResponseWriter writer;
    private final @Nullable ServerAuthenticationEntryPoint delegate;

    /**
     * Creates an instance that answers 401 without a {@code WWW-Authenticate} header.
     *
     * @param writer the writer provided by web-kit
     */
    public ProblemAuthenticationEntryPoint(ProblemResponseWriter writer) {
        this(writer, null);
    }

    /**
     * Creates an instance that takes the status and headers from the delegate.
     *
     * @param writer the writer provided by web-kit
     * @param delegate the one to ask first, may be {@code null}
     */
    public ProblemAuthenticationEntryPoint(ProblemResponseWriter writer, @Nullable ServerAuthenticationEntryPoint delegate) {
        this.writer = writer;
        this.delegate = delegate;
    }

    @Override
    public Mono<Void> commence(ServerWebExchange exchange, AuthenticationException exception) {
        return Mono.defer(() -> writer.write(exchange, HttpStatus.UNAUTHORIZED, exception,
                target -> delegate != null ? delegate.commence(target, exception) : Mono.empty()));
    }
}
