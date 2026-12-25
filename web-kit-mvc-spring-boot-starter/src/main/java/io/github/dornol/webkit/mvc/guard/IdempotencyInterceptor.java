package io.github.dornol.webkit.mvc.guard;

import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.internal.IdempotencyGuard;
import io.github.dornol.webkit.web.internal.RequestHash;
import io.github.dornol.webkit.web.internal.StoredResponse;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** Decides whether a request for an {@link Idempotent} method is processed, answered from the store or rejected. */
final class IdempotencyInterceptor implements HandlerInterceptor {

    private final IdempotencyGuard guard;

    IdempotencyInterceptor(IdempotencyGuard guard) {
        this.guard = guard;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException, ServletException {
        if (!(handler instanceof HandlerMethod method) || !method.hasMethodAnnotation(Idempotent.class)) {
            return true;
        }
        String clientKey = IdempotencyGuard.checkKey(request.getHeader(IdempotencyGuard.HEADER));
        if (!(request.getAttribute(IdempotencyFilter.EXCHANGE_ATTRIBUTE) instanceof IdempotentExchange exchange)) {
            throw new IllegalStateException("@Idempotent needs the IdempotencyFilter of web-kit");
        }
        if (exchange.claim() != null) {
            // An asynchronous dispatch of a request that is already being processed.
            return true;
        }

        IdempotencyGuard.Decision decision = guard.decide(request.getRemoteUser(), request.getMethod(),
                request.getRequestURI(), clientKey, fingerprint(request, exchange));
        if (decision.stored() != null) {
            replay(decision.stored(), response);
            return false;
        }
        exchange.start(Objects.requireNonNull(decision.claim()));
        return true;
    }

    private static void replay(StoredResponse stored, HttpServletResponse response) throws IOException {
        response.setStatus(stored.status());
        stored.headers().forEach(header -> response.addHeader(header.name(), header.value()));
        response.setHeader(IdempotencyGuard.REPLAYED_HEADER, "true");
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
