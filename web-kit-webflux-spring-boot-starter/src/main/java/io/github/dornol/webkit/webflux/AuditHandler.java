package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.audit.AuditRecord;
import io.github.dornol.webkit.web.internal.AuditLog;
import io.github.dornol.webkit.web.internal.IdempotencyGuard;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.scheduler.Schedulers;

/** Writes the record of an audited request when it is finished, because only then the status is known. */
final class AuditHandler extends CompletionHandler {

    /** Not the attribute of the request log, which has the user only if the application wants that. */
    static final String USER_ATTRIBUTE = AuditHandler.class.getName() + ".USER";

    private final AuditLog log;

    AuditHandler(AuditLog log) {
        this.log = log;
    }

    @Override
    Completion start(ServerHttpRequest request) {
        Instant time = Instant.now();
        return (status, exchange) -> {
            String action = exchange != null
                    ? AuditLog.action(exchange.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE)) : null;
            // A replayed response belongs to a request that has its own record.
            if (action != null
                    && !exchange.getResponse().getHeaders().containsHeader(IdempotencyGuard.REPLAYED_HEADER)) {
                AuditRecord entry = entry(time, action, status, exchange);
                // Writers may block, so keep them away from the threads that serve the requests.
                Schedulers.boundedElastic().schedule(() -> log.write(entry));
            }
        };
    }

    private static AuditRecord entry(
            Instant time, String action, @Nullable Integer status, ServerWebExchange exchange) {
        return new AuditRecord(time, action, exchange.getAttribute(USER_ATTRIBUTE),
                Exchanges.address(exchange), exchange.getRequest().getMethod().name(), Exchanges.path(exchange),
                AuditLog.pathVariables(exchange.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE)),
                status, exchange.getAttribute(Exchanges.CODE_ATTRIBUTE), Exchanges.traceId(exchange));
    }
}
