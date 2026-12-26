package io.github.dornol.webkit.web.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Passes every request for a controller method on to the {@link AuditWriter} of the application, whether it succeeded or
 * not.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Audited {

    /**
     * Names the action. It stays the same when the path or the method is renamed.
     *
     * @return the name, such as {@code order.cancel}
     */
    String value();
}
