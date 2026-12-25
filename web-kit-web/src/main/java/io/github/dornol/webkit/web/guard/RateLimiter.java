package io.github.dornol.webkit.web.guard;

import io.github.dornol.webkit.web.internal.RateLimitException;
import io.github.dornol.webkit.web.internal.RateLimitGuard;
import io.github.dornol.webkit.web.internal.RequestHash;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Limits how often something may happen, for limits that {@link RateLimit} cannot express, such as text messages per
 * phone number or login attempts per account. Applications inject it.
 *
 * <p>It waits for the store, so call it on a thread that may block when using WebFlux.
 */
public final class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private final ObjectProvider<RateLimitStore> store;
    private final String keyPrefix;

    /** Services that share a store are told apart by their name. */
    RateLimiter(ObjectProvider<RateLimitStore> store, String applicationName) {
        this.store = store;
        this.keyPrefix = "web-kit:rate-limit:" + applicationName + ":";
    }

    /**
     * Counts one use, and throws an exception that is answered with 429 if there have been too many. If the store cannot
     * be reached, the use is allowed.
     *
     * @param name what is limited, such as {@code "sms"}
     * @param key who or what it is counted for, such as a phone number. Only a hash of it is stored
     * @param requests how many uses are allowed, at least 1
     * @param per in which time they are allowed, at least one second. It starts with the first use
     */
    public void acquire(String name, String key, int requests, Duration per) {
        if (requests < 1 || per.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("A rate limit needs at least 1 request and 1 second, but \"" + name
                    + "\" has " + requests + " per " + per);
        }
        RateLimitStore target = store.getIfAvailable();
        if (target == null) {
            throw RateLimitGuard.missingStore("RateLimiter");
        }
        String hash = new RequestHash().add(name).add(key).add(requests + "/" + per).toHex();
        RateLimitStore.Usage usage;
        try {
            usage = target.add(keyPrefix + hash, per);
        }
        catch (RuntimeException ex) {
            // A limit is no reason to turn everybody away.
            log.warn("Could not check the rate limit of {}, so the request is allowed: {}", name, ex.toString());
            return;
        }
        if (usage.count() > requests) {
            throw new RateLimitException(usage.remaining());
        }
    }
}
