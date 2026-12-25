package io.github.dornol.webkit.web.guard;

import io.github.dornol.webkit.web.internal.RateLimitGuard;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/**
 * Auto-configuration for {@link RateLimiter} and what {@link RateLimit} needs. It uses the {@link RateLimitStore} bean of
 * the application, or Redis if the application is connected to one.
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
        "io.github.dornol.webkit.web.openapi.OpenApiErrorsAutoConfiguration"})
@ConditionalOnWebApplication
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
public final class RateLimitStoreAutoConfiguration {

    RateLimitStoreAutoConfiguration() {
    }

    @Bean
    RateLimiter webKitRateLimiter(ObjectProvider<RateLimitStore> store, Environment environment) {
        return new RateLimiter(store, environment.getProperty("spring.application.name", ""));
    }

    @Bean
    RateLimitGuard webKitRateLimitGuard(RateLimiter limiter, ObjectProvider<RateLimitStore> store) {
        return new RateLimitGuard(limiter, store);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = RateLimitGuard.STORE_PROPERTY, havingValue = "memory")
    static class MemoryConfiguration {

        @Bean
        @ConditionalOnMissingBean(RateLimitStore.class)
        MemoryRateLimitStore webKitRateLimitStore() {
            return new MemoryRateLimitStore(System::nanoTime);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(RedisConnectionFactory.class)
    @ConditionalOnProperty(name = RateLimitGuard.STORE_PROPERTY, havingValue = "redis", matchIfMissing = true)
    static class RedisConfiguration {

        @Bean
        @ConditionalOnMissingBean(RateLimitStore.class)
        @ConditionalOnSingleCandidate(RedisConnectionFactory.class)
        RedisRateLimitStore webKitRateLimitStore(RedisConnectionFactory connectionFactory) {
            return new RedisRateLimitStore(connectionFactory);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(GlobalOperationCustomizer.class)
    static class OpenApiConfiguration {

        /** Only together with the other errors, which bring the schema. springdoc keeps the order of the beans. */
        @Bean
        @ConditionalOnBean(name = "webKitErrorResponsesCustomizer")
        GlobalOperationCustomizer webKitRateLimitErrorsCustomizer() {
            return new RateLimitErrorsCustomizer();
        }
    }
}
