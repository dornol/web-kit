package io.github.dornol.webkit.mvc.guard;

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
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Auto-configuration that makes {@link RateLimit} work with Spring MVC. */
@AutoConfiguration(after = RateLimitStoreAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
public final class RateLimitAutoConfiguration {

    RateLimitAutoConfiguration() {
    }

    @Bean
    WebMvcConfigurer webKitRateLimitConfigurer(RateLimitGuard guard) {
        return new WebMvcConfigurer() {

            /** Comes before the one for idempotent requests, so that a rejected request does not use up its key. */
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new RateLimitInterceptor(guard)).order(Ordered.LOWEST_PRECEDENCE - 1);
            }
        };
    }

    @Bean
    SmartInitializingSingleton webKitRateLimitCheck(RateLimitGuard guard,
            @Qualifier("requestMappingHandlerMapping") ObjectProvider<RequestMappingHandlerMapping> mapping) {
        return () -> mapping.ifAvailable(handlers -> guard.check(handlers.getHandlerMethods().values()));
    }
}
