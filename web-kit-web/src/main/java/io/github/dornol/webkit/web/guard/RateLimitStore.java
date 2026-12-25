package io.github.dornol.webkit.web.guard;

import java.time.Duration;

/**
 * Counts requests for {@link RateLimit} and {@link RateLimiter}. Applications may provide their own implementation as a
 * bean. Counting has to be atomic across all servers.
 *
 * <p>If it throws, the request is allowed.
 */
@FunctionalInterface
public interface RateLimitStore {

    /**
     * Adds one to the counter of the key. A key without a counter gets a new one that disappears after the given time.
     *
     * @param key the key
     * @param per how long a new counter is kept. Existing ones keep their time
     * @return the counter including this request
     */
    Usage add(String key, Duration per);

    /**
     * The state of a counter.
     *
     * @param count the number of requests so far
     * @param remaining the time until the counter starts again
     */
    record Usage(long count, Duration remaining) {
    }
}
