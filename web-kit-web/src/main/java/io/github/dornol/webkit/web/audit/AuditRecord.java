package io.github.dornol.webkit.web.audit;

import java.time.Instant;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * A finished request for an {@link Audited} method. The query string and the body are left out on purpose, because they
 * may contain secrets.
 *
 * @param time when the request came in
 * @param action the name in {@link Audited}
 * @param user the name of the user, or {@code null} without login
 * @param address the IP address of the client, or {@code null} if it is unknown
 * @param method the request method
 * @param path the request path
 * @param pathVariables the variables in the path, such as {@code id} for {@code /orders/{id}}
 * @param status the response status, or {@code null} if the client went away before the response, which only WebFlux
 *     notices
 * @param code the {@code code} of an error response, or {@code null}
 * @param traceId the trace id, or {@code null} without tracing
 */
public record AuditRecord(Instant time, String action, @Nullable String user, @Nullable String address, String method,
        String path, Map<String, String> pathVariables, @Nullable Integer status, @Nullable String code,
        @Nullable String traceId) {

    /** Copies the variables. */
    public AuditRecord {
        pathVariables = Map.copyOf(pathVariables);
    }

    /**
     * Returns whether the request succeeded.
     *
     * @return {@code true} if the status is known and not an error
     */
    public boolean succeeded() {
        return status != null && status < 400;
    }
}
