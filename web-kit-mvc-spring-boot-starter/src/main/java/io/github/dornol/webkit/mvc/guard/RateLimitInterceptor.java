package io.github.dornol.webkit.mvc.guard;

import io.github.dornol.webkit.web.guard.RateLimit;
import io.github.dornol.webkit.web.internal.RateLimitGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** Counts requests for methods with {@link RateLimit}. */
final class RateLimitInterceptor implements HandlerInterceptor {

    private static final String COUNTED_ATTRIBUTE = RateLimitInterceptor.class.getName();

    private final RateLimitGuard guard;

    RateLimitInterceptor(RateLimitGuard guard) {
        this.guard = guard;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod method && RateLimitGuard.isLimited(method)
                // An asynchronous result comes by here a second time.
                && request.getAttribute(COUNTED_ATTRIBUTE) == null) {
            request.setAttribute(COUNTED_ATTRIBUTE, true);
            guard.acquire(method, request.getRemoteUser(), request.getRemoteAddr());
        }
        return true;
    }
}
