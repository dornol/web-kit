package io.github.dornol.webkit.web.logging;

import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Mono;

/** Logs the calls of WebClient. */
final class ClientLoggingFilter implements ExchangeFilterFunction {

    private final ClientLog log;

    ClientLoggingFilter(ClientLog log) {
        this.log = log;
    }

    @Override
    public Mono<ClientResponse> filter(ClientRequest request, ExchangeFunction next) {
        if (log.isExcluded(request.url())) {
            return next.exchange(request);
        }
        // Retries subscribe again, and every attempt is a call.
        return Mono.defer(() -> {
            long start = System.nanoTime();
            // The caller may cancel after it has got the response.
            AtomicBoolean written = new AtomicBoolean();
            return next.exchange(request)
                    .doOnNext(response -> write(written, request, start, response.statusCode().value(), null))
                    .doOnError(ex -> write(written, request, start, null, ex))
                    .doOnCancel(() -> write(written, request, start, null, null));
        });
    }

    private void write(AtomicBoolean written, ClientRequest request, long start, @Nullable Integer status,
            @Nullable Throwable failure) {
        if (written.compareAndSet(false, true)) {
            log.write(request.method(), request.url(), start, status, failure);
        }
    }
}
