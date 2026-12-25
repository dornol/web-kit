package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.internal.Problems;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.handler.TracingObservationHandler.TracingContext;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext;
import org.springframework.util.ClassUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/** Copies the trace id of the request to a response header. It never creates one. */
final class TraceIdFilter implements WebFilter, Ordered {

    private static final boolean TRACING =
            ClassUtils.isPresent("io.micrometer.tracing.handler.TracingObservationHandler",
                    TraceIdFilter.class.getClassLoader());

    private final String headerName;

    TraceIdFilter(String headerName) {
        this.headerName = headerName;
    }

    /** Before Spring Security, and before filters of the application that could fail. */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String traceId = TRACING ? ObservedTrace.id(exchange) : null;
        if (traceId == null) {
            traceId = MDC.get(Problems.TRACE_ID);
        }
        if (StringUtils.hasLength(traceId)) {
            exchange.getResponse().getHeaders().set(headerName, traceId);
            exchange.getAttributes().put(Exchanges.TRACE_ID_ATTRIBUTE, traceId);
        }
        return chain.filter(exchange);
    }

    /** The MDC is usually empty in WebFlux, but the observation of the request knows its trace. */
    private static final class ObservedTrace {

        static @Nullable String id(ServerWebExchange exchange) {
            TracingContext context = ServerRequestObservationContext.findCurrent(exchange.getAttributes())
                    .map(observation -> observation.<TracingContext>get(TracingContext.class)).orElse(null);
            Span span = context != null ? context.getSpan() : null;
            return span != null ? span.context().traceId() : null;
        }
    }
}
