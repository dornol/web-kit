package io.github.dornol.webkit.web.guard;

import io.github.dornol.webkit.web.internal.IdempotencyException;
import io.github.dornol.webkit.web.internal.RateLimitException;
import io.github.dornol.webkit.web.internal.RateLimitGuard;
import io.swagger.v3.oas.models.Operation;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springframework.web.method.HandlerMethod;

/** Documents the 429 of {@link RateLimit}. */
final class RateLimitErrorsCustomizer implements GlobalOperationCustomizer {

    @Override
    public Operation customize(Operation operation, HandlerMethod handlerMethod) {
        if (RateLimitGuard.isLimited(handlerMethod)) {
            IdempotencyErrorsCustomizer.add(operation, RateLimitException.STATUS, RateLimitException.CODE,
                    IdempotencyException.englishText(RateLimitException.CODE));
        }
        return operation;
    }
}
