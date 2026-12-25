package io.github.dornol.webkit.web.internal;

import io.github.dornol.webkit.web.guard.RateLimit;
import io.github.dornol.webkit.web.guard.RateLimitStore;
import io.github.dornol.webkit.web.guard.RateLimiter;
import java.lang.reflect.Method;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;

/** Applies the limits of controller methods with {@link RateLimit}. */
public final class RateLimitGuard {

    public static final String STORE_PROPERTY = "web-kit.guard.rate-limit.store";

    private final RateLimiter limiter;
    private final ObjectProvider<RateLimitStore> store;
    private final Map<Method, List<Limit>> limits = new ConcurrentHashMap<>();

    public RateLimitGuard(RateLimiter limiter, ObjectProvider<RateLimitStore> store) {
        this.limiter = limiter;
        this.store = store;
    }

    public static boolean isLimited(HandlerMethod method) {
        return AnnotatedElementUtils.hasAnnotation(method.getMethod(), RateLimit.class)
                || AnnotatedElementUtils.hasAnnotation(method.getMethod(), RateLimit.List.class);
    }

    /** Mistakes would show only when a request comes in, so look for them at startup. */
    public void check(Collection<HandlerMethod> methods) {
        for (HandlerMethod method : methods) {
            if (!isLimited(method)) {
                continue;
            }
            for (Limit limit : limits(method)) {
                if (limit.requests < 1 || limit.per.compareTo(Duration.ofSeconds(1)) < 0) {
                    throw new IllegalStateException(
                            "@RateLimit on " + method + " needs at least 1 request and 1 second");
                }
            }
            if (store.getIfAvailable() == null) {
                throw missingStore("@RateLimit on " + method);
            }
        }
    }

    public static IllegalStateException missingStore(String user) {
        return new IllegalStateException(user + " needs a store. Add spring-boot-starter-data-redis, set "
                + STORE_PROPERTY + "=memory to count on each server alone, or provide a RateLimitStore bean");
    }

    /** Counts a request, and throws if there have been too many. */
    public void acquire(HandlerMethod method, @Nullable String user, @Nullable String address) {
        String client = user != null ? "user " + user : "address " + (address != null ? network(address) : "");
        for (Limit limit : limits(method)) {
            limiter.acquire(limit.name, client, limit.requests, limit.per);
        }
    }

    private List<Limit> limits(HandlerMethod method) {
        return limits.computeIfAbsent(method.getMethod(), key ->
                AnnotatedElementUtils.findMergedRepeatableAnnotations(key, RateLimit.class, RateLimit.List.class)
                        .stream().map(limit -> new Limit(key.toGenericString(), limit.requests(),
                                DurationStyle.detectAndParse(limit.per()))).toList());
    }

    /** Whoever has an IPv6 address usually has all 2^64 of its network, so these count as one. */
    static String network(String address) {
        if (address.indexOf(':') < 0) {
            return address;
        }
        try {
            // Does not ask a name server, because there are no names with a colon.
            InetAddress parsed = InetAddress.getByName(address.replaceFirst("%[^]]*", ""));
            return parsed instanceof Inet6Address
                    ? HexFormat.of().formatHex(parsed.getAddress(), 0, 8) : parsed.getHostAddress();
        }
        catch (UnknownHostException ex) {
            return address;
        }
    }

    private record Limit(String name, int requests, Duration per) {
    }
}
