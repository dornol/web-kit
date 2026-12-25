package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.guard.RateLimit;
import io.github.dornol.webkit.web.guard.RateLimitStoreAutoConfiguration;
import io.github.dornol.webkit.web.internal.RateLimitGuard;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.reactive.result.method.annotation.RequestMappingHandlerAdapter;
import org.springframework.web.reactive.result.method.annotation.RequestMappingHandlerMapping;

/** Auto-configuration that makes {@link RateLimit} work with Spring WebFlux. */
@AutoConfiguration(after = {RateLimitStoreAutoConfiguration.class, IdempotencyAutoConfiguration.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
public final class RateLimitAutoConfiguration {

    RateLimitAutoConfiguration() {
    }

    @Bean
    RateLimitedHandlerAdapter webKitRateLimitedHandlerAdapter(RateLimitGuard guard,
            IdempotentHandlerAdapter idempotent,
            @Qualifier("requestMappingHandlerAdapter") ObjectProvider<RequestMappingHandlerAdapter> adapter) {
        return new RateLimitedHandlerAdapter(guard, idempotent, adapter);
    }

    @Bean
    SmartInitializingSingleton webKitRateLimitCheck(RateLimitGuard guard,
            @Qualifier("requestMappingHandlerMapping") ObjectProvider<RequestMappingHandlerMapping> mapping) {
        return () -> mapping.ifAvailable(handlers -> guard.check(handlers.getHandlerMethods().values()));
    }
}
