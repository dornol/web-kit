package io.github.dornol.webkit.mvc.guard;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;
import java.io.IOException;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** Decides whether a request for an {@link Idempotent} method is processed, answered from the store or rejected. */
final class IdempotencyInterceptor implements HandlerInterceptor {

    static final String REPLAYED_HEADER = "Idempotency-Replayed";

    private static final int MAX_KEY_LENGTH = 255;

    private final ObjectProvider<IdempotencyStore> store;
    private final Duration inProgressTtl;
    private final String keyPrefix;

    /** Services that share a Redis are told apart by their name. */
    IdempotencyInterceptor(ObjectProvider<IdempotencyStore> store, IdempotencyProperties properties,
            String applicationName) {
        this.store = store;
        this.inProgressTtl = properties.inProgressTtl();
        this.keyPrefix = "web-kit:idempotency:" + applicationName + ":";
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException, ServletException {
        if (!(handler instanceof HandlerMethod method) || !method.hasMethodAnnotation(Idempotent.class)) {
            return true;
        }
        String clientKey = request.getHeader(IdempotencyFilter.HEADER);
        if (clientKey == null || clientKey.isBlank() || clientKey.length() > MAX_KEY_LENGTH) {
            throw IdempotencyException.keyRequired();
        }
        if (!(request.getAttribute(IdempotencyFilter.EXCHANGE_ATTRIBUTE) instanceof IdempotentExchange exchange)) {
            throw new IllegalStateException("@Idempotent needs the IdempotencyFilter of web-kit");
        }
        if (exchange.claim() != null) {
            // An asynchronous dispatch of a request that is already being processed.
            return true;
        }

        String key = keyPrefix + new RequestHash().add(request.getRemoteUser()).add(request.getMethod())
                .add(request.getRequestURI()).add(clientKey).toHex();
        String fingerprint = fingerprint(request, exchange);
        String mark = StoredResponse.inProgress(fingerprint);
        StoredResponse stored = claim(key, fingerprint, mark);
        if (stored == null) {
            exchange.start(new IdempotentExchange.Claim(key, fingerprint, mark));
            return true;
        }
        replay(stored, response);
        return false;
    }

    /** Returns {@code null} if this request may be processed, or the response of an earlier one. */
    private @Nullable StoredResponse claim(String key, String fingerprint, String mark) {
        String existing;
        try {
            existing = store.getObject().putIfAbsent(key, mark, inProgressTtl);
            if (existing == null) {
                return null;
            }
            if (StoredResponse.fingerprint(existing).equals(fingerprint) && !StoredResponse.isInProgress(existing)) {
                return StoredResponse.decode(existing);
            }
        }
        catch (RuntimeException ex) {
            throw IdempotencyException.storeFailed(ex);
        }
        throw StoredResponse.fingerprint(existing).equals(fingerprint)
                ? IdempotencyException.inProgress() : IdempotencyException.keyReused();
    }

    private static void replay(StoredResponse stored, HttpServletResponse response) throws IOException {
        response.setStatus(stored.status());
        stored.headers().forEach(header -> response.addHeader(header.name(), header.value()));
        response.setHeader(REPLAYED_HEADER, "true");
        if (stored.body().length > 0) {
            response.setContentLength(stored.body().length);
            response.getOutputStream().write(stored.body());
        }
    }

    private static String fingerprint(HttpServletRequest request, IdempotentExchange exchange)
            throws IOException, ServletException {
        RequestHash hash = new RequestHash().add(request.getQueryString());
        String contentType = request.getContentType() != null
                ? request.getContentType().toLowerCase(Locale.ROOT) : "";
        if (contentType.startsWith("multipart/")) {
            // The body has been parsed already, and its boundaries are different every time.
            for (Part part : request.getParts()) {
                hash.add(part.getName()).add(part.getSubmittedFileName());
                try (var content = part.getInputStream()) {
                    hash.add(content.readAllBytes());
                }
            }
        }
        else if (contentType.startsWith("application/x-www-form-urlencoded")) {
            // Whoever asks for a parameter first, for example Spring Security, uses up the body.
            for (Map.Entry<String, String[]> parameter : new TreeMap<>(request.getParameterMap()).entrySet()) {
                hash.add(parameter.getKey()).add(Integer.toString(parameter.getValue().length));
                for (String value : parameter.getValue()) {
                    hash.add(value);
                }
            }
        }
        else {
            hash.add(exchange.readBody());
        }
        return hash.toHex();
    }
}
