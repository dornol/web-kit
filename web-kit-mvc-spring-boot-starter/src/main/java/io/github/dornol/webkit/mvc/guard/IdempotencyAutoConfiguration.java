package io.github.dornol.webkit.mvc.guard;

import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.guard.IdempotencyStoreAutoConfiguration;
import io.github.dornol.webkit.web.internal.IdempotencyGuard;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Auto-configuration that makes {@link Idempotent} work with Spring MVC. */
@AutoConfiguration(after = IdempotencyStoreAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
public final class IdempotencyAutoConfiguration {

    IdempotencyAutoConfiguration() {
    }

    @Bean
    FilterRegistrationBean<IdempotencyFilter> webKitIdempotencyFilter(IdempotencyGuard guard) {
        FilterRegistrationBean<IdempotencyFilter> registration =
                new FilterRegistrationBean<>(new IdempotencyFilter(guard));
        registration.setOrder(Ordered.LOWEST_PRECEDENCE);
        return registration;
    }

    @Bean
    WebMvcConfigurer webKitIdempotencyConfigurer(IdempotencyGuard guard) {
        return new WebMvcConfigurer() {

            /** Runs last, so that interceptors of the application can still reject a repeated request. */
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new IdempotencyInterceptor(guard)).order(Ordered.LOWEST_PRECEDENCE);
            }
        };
    }

    /** Without a store every request would fail, so say it at startup. */
    @Bean
    SmartInitializingSingleton webKitIdempotencyStoreCheck(IdempotencyGuard guard,
            @Qualifier("requestMappingHandlerMapping") ObjectProvider<RequestMappingHandlerMapping> mapping) {
        return () -> {
            RequestMappingHandlerMapping handlers = mapping.getIfAvailable();
            if (handlers == null || guard.hasStore()) {
                return;
            }
            for (HandlerMethod method : handlers.getHandlerMethods().values()) {
                if (method.hasMethodAnnotation(Idempotent.class)) {
                    throw IdempotencyGuard.missingStore(method);
                }
            }
        };
    }
}
