package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.internal.IdempotencyGuard;
import io.github.dornol.webkit.web.internal.StoredResponse;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.codec.multipart.Part;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.util.MultiValueMap;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebExchangeDecorator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * An exchange that does nothing special until the handler adapter has found an {@link Idempotent} method. From then on
 * it stores the response before the client gets it.
 */
final class IdempotentExchange extends ServerWebExchangeDecorator {

    static final String ATTRIBUTE = IdempotentExchange.class.getName();

    private final IdempotencyGuard guard;
    private final Request request;
    private final Response response;
    private volatile boolean claiming;
    private volatile IdempotencyGuard.@Nullable Claim claim;
    private volatile @Nullable MultiValueMap<String, Part> parts;

    IdempotentExchange(ServerWebExchange exchange, IdempotencyGuard guard) {
        super(exchange);
        this.guard = guard;
        this.request = new Request(exchange.getRequest());
        this.response = new Response(exchange.getResponse());
        exchange.getAttributes().put(ATTRIBUTE, this);
    }

    @Override
    public ServerHttpRequest getRequest() {
        return request;
    }

    @Override
    public ServerHttpResponse getResponse() {
        return response;
    }

    @Override
    public Mono<MultiValueMap<String, Part>> getMultipartData() {
        MultiValueMap<String, Part> replaced = parts;
        return replaced != null ? Mono.just(replaced) : super.getMultipartData();
    }

    /** Lets the controller read a body that has been read already. */
    void replaceBody(byte[] body) {
        request.body = body;
    }

    /** Lets the controller read parts that have been read already. */
    void replaceParts(MultiValueMap<String, Part> parts) {
        this.parts = parts;
    }

    /** From now on the request is processed to the end, even if the client goes away. */
    void claiming() {
        claiming = true;
    }

    boolean isClaiming() {
        return claiming;
    }

    /** Stores the response from now on. */
    void start(IdempotencyGuard.Claim claim) {
        response.getHeaders().headerNames().forEach(
                name -> response.headersBefore.add(name.toLowerCase(Locale.ROOT)));
        this.claim = claim;
    }

    boolean isClaimed() {
        return claim != null;
    }

    /** Lets the client try again with the same key. */
    Mono<Void> release() {
        IdempotencyGuard.Claim current = takeClaim();
        return current != null ? blocking(() -> guard.release(current)) : Mono.empty();
    }

    /** Stores the response, unless that has happened already. */
    Mono<Void> finish(byte[] body) {
        IdempotencyGuard.Claim current = takeClaim();
        if (current == null) {
            return Mono.empty();
        }
        HttpStatusCode status = response.getStatusCode();
        int value = status != null ? status.value() : 200;
        if (IdempotencyGuard.isTemporary(value)) {
            return blocking(() -> guard.release(current));
        }
        StoredResponse stored = new StoredResponse(current.fingerprint(), value, response.headersToStore(), body);
        return blocking(() -> guard.save(current, stored));
    }

    private synchronized IdempotencyGuard.@Nullable Claim takeClaim() {
        IdempotencyGuard.Claim current = claim;
        claim = null;
        return current;
    }

    /** The stores block, so keep them away from the threads that serve the requests. */
    private static Mono<Void> blocking(Runnable action) {
        return Mono.<Void>fromRunnable(action).subscribeOn(Schedulers.boundedElastic());
    }

    private static final class Request extends ServerHttpRequestDecorator {

        private volatile byte @Nullable [] body;

        Request(ServerHttpRequest request) {
            super(request);
        }

        @Override
        public Flux<DataBuffer> getBody() {
            byte[] replaced = body;
            return replaced != null ? BufferedPart.buffers(replaced) : super.getBody();
        }
    }

    private final class Response extends ServerHttpResponseDecorator {

        private final Set<String> headersBefore = new HashSet<>();

        Response(ServerHttpResponse response) {
            super(response);
        }

        @Override
        public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
            if (!isClaimed()) {
                return super.writeWith(body);
            }
            return BufferedPart.bytes(Flux.from(body), -1).flatMap(bytes -> finish(bytes)
                    .then(Mono.defer(() -> super.writeWith(Mono.fromSupplier(() -> bufferFactory().wrap(bytes))))));
        }

        @Override
        public Mono<Void> writeAndFlushWith(Publisher<? extends Publisher<? extends DataBuffer>> body) {
            return isClaimed() ? writeWith(Flux.from(body).concatMap(part -> part)) : super.writeAndFlushWith(body);
        }

        @Override
        public Mono<Void> setComplete() {
            return finish(new byte[0]).then(Mono.defer(super::setComplete));
        }

        private List<StoredResponse.Header> headersToStore() {
            List<StoredResponse.Header> result = new ArrayList<>();
            HttpHeaders headers = getHeaders();
            String contentType = headers.getFirst(HttpHeaders.CONTENT_TYPE);
            if (contentType != null) {
                result.add(new StoredResponse.Header(HttpHeaders.CONTENT_TYPE, contentType));
            }
            headers.forEach((name, values) -> {
                // Filters in front add their headers to repeated responses themselves.
                if (IdempotencyGuard.isStoredHeader(name) && !headersBefore.contains(name.toLowerCase(Locale.ROOT))) {
                    values.forEach(value -> result.add(new StoredResponse.Header(name, value)));
                }
            });
            return result;
        }
    }
}
