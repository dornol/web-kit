package io.github.dornol.webkit.web.internal;

import io.github.dornol.webkit.web.audit.AuditRecord;
import io.github.dornol.webkit.web.audit.AuditWriter;
import io.github.dornol.webkit.web.audit.Audited;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.util.StringUtils;
import org.springframework.web.method.HandlerMethod;

/** Passes requests for {@link Audited} methods on to the writers of the application. */
public final class AuditLog {

    private static final Logger log = LoggerFactory.getLogger(AuditLog.class);

    private final ObjectProvider<AuditWriter> writers;

    /** The writers are looked up when needed, so that they may depend on anything. */
    public AuditLog(ObjectProvider<AuditWriter> writers) {
        this.writers = writers;
    }

    /** Returns the name of the action, or {@code null} if the handler is not audited. */
    public static @Nullable String action(@Nullable Object handler) {
        Audited audited = handler instanceof HandlerMethod method ? method.getMethodAnnotation(Audited.class) : null;
        return audited != null ? audited.value() : null;
    }

    /** Nobody would notice missing records, so look for mistakes at startup. */
    public void check(Collection<HandlerMethod> methods) {
        for (HandlerMethod method : methods) {
            String action = action(method);
            if (action == null) {
                continue;
            }
            if (!StringUtils.hasText(action)) {
                throw new IllegalStateException("@Audited on " + method + " needs a name for the action");
            }
            if (writers.stream().findAny().isEmpty()) {
                throw new IllegalStateException("@Audited on " + method + " needs an AuditWriter bean");
            }
        }
    }

    public void write(AuditRecord entry) {
        RequestLog.withTraceId(entry.traceId(), () -> writers.orderedStream().forEach(writer -> write(writer, entry)));
    }

    private static void write(AuditWriter writer, AuditRecord entry) {
        try {
            writer.write(entry);
        }
        catch (RuntimeException ex) {
            log.error("AuditWriter {} failed for {}", writer.getClass().getName(),
                    RequestLog.clean(entry.toString()), ex);
        }
    }

    /** The frameworks keep the variables as an attribute without a type. */
    public static Map<String, String> pathVariables(@Nullable Object attribute) {
        Map<String, String> variables = new LinkedHashMap<>();
        if (attribute instanceof Map<?, ?> map) {
            map.forEach((name, value) -> variables.put(String.valueOf(name), String.valueOf(value)));
        }
        return variables;
    }
}
