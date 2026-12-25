package io.github.dornol.webkit.web.guard;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Limits how often one client may call a controller method. Further requests get 429 with a {@code Retry-After} header.
 *
 * <p>Requests count per user, or per IP address without login. To count by something else, such as a phone number, use
 * {@link RateLimiter}. Repeat the annotation for several limits, such as 5 per minute and 20 per day.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Repeatable(RateLimit.List.class)
public @interface RateLimit {

    /**
     * How many requests are allowed.
     *
     * @return the number of requests, at least 1
     */
    int requests();

    /**
     * In which time they are allowed. It starts with the first request.
     *
     * @return the time in the format of Spring Boot, such as {@code 30s}, {@code 1m} or {@code 1d}
     */
    String per();

    /** Holds several limits. The compiler adds it. */
    @Documented
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @interface List {

        /**
         * The limits.
         *
         * @return the limits
         */
        RateLimit[] value();
    }
}
