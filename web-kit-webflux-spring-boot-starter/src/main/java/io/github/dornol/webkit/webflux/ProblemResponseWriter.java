package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.internal.Problems;
import io.github.dornol.webkit.web.internal.WebKitMessages;
import java.util.Objects;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Writes problem responses for Spring Security, in the same format as all others.
 *
 * <p>Applications only inject it, to create a {@link ProblemAuthenticationEntryPoint} or a
 * {@link ProblemAccessDeniedHandler} of their own.
 */
public final class ProblemResponseWriter {

    private final WebKitMessages messages;
    private final ErrorRecorder recorder;
    private final ProblemRenderer renderer;

    ProblemResponseWriter(WebKitMessages messages, ErrorRecorder recorder, ProblemRenderer renderer) {
        this.messages = messages;
        this.recorder = recorder;
        this.renderer = renderer;
    }

    /** Lets the delegate choose the status and headers, and then writes the body. */
    Mono<Void> write(ServerWebExchange exchange, HttpStatusCode defaultStatus, Exception exception,
            Delegate delegate) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.empty();
        }
        response.setStatusCode(defaultStatus);
        return delegate.handle(exchange.mutate().response(new StatusOnlyResponse(response)).build())
                .then(Mono.defer(() -> write(
                        exchange, Objects.requireNonNullElse(response.getStatusCode(), defaultStatus), exception)));
    }

    private Mono<Void> write(ServerWebExchange exchange, HttpStatusCode status, Exception exception) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        Exchanges.withLocale(exchange, () -> {
            problem.setDetail(Problems.fixedDetail(status, messages));
            return problem;
        });
        recorder.record(exchange, status.value(), Problems.code(problem, status), exception);
        return renderer.render(exchange, problem, status, new HttpHeaders(), exception);
    }

    /** An entry point or an access denied handler. */
    @FunctionalInterface
    interface Delegate {

        Mono<Void> handle(ServerWebExchange exchange);
    }
}
