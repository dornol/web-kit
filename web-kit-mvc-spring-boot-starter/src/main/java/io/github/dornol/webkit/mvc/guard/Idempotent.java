package io.github.dornol.webkit.mvc.guard;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Processes requests with the same {@code Idempotency-Key} header only once. Repeated requests get the stored
 * response. The key counts per user, HTTP method and path.
 *
 * <p>The response is held in memory until it is complete, so this is not for streaming or large downloads.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Idempotent {
}
