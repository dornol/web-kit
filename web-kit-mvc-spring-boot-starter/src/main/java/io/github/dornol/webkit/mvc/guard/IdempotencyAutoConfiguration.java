package io.github.dornol.webkit.mvc.guard;

import javax.sql.DataSource;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Auto-configuration for {@link Idempotent}. It uses the {@link IdempotencyStore} bean of the application, or Redis if
 * the application is connected to one. A database is only used on request, because it needs a table.
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "io.github.dornol.webkit.mvc.openapi.OpenApiErrorsAutoConfiguration"})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
@EnableConfigurationProperties(IdempotencyProperties.class)
public final class IdempotencyAutoConfiguration {

    private static final String STORE_PROPERTY = "web-kit.guard.idempotency.store";

    IdempotencyAutoConfiguration() {
    }

    @Bean
    FilterRegistrationBean<IdempotencyFilter> webKitIdempotencyFilter(
            ObjectProvider<IdempotencyStore> store, IdempotencyProperties properties) {
        FilterRegistrationBean<IdempotencyFilter> registration =
                new FilterRegistrationBean<>(new IdempotencyFilter(store, properties));
        registration.setOrder(Ordered.LOWEST_PRECEDENCE);
        return registration;
    }

    @Bean
    WebMvcConfigurer webKitIdempotencyConfigurer(ObjectProvider<IdempotencyStore> store,
            IdempotencyProperties properties, Environment environment) {
        String applicationName = environment.getProperty("spring.application.name", "");
        return new WebMvcConfigurer() {

            /** Runs last, so that interceptors of the application can still reject a repeated request. */
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new IdempotencyInterceptor(store, properties, applicationName))
                        .order(Ordered.LOWEST_PRECEDENCE);
            }
        };
    }

    /** Without a store every request would fail, so say it at startup. */
    @Bean
    SmartInitializingSingleton webKitIdempotencyStoreCheck(ObjectProvider<IdempotencyStore> store,
            @Qualifier("requestMappingHandlerMapping") ObjectProvider<RequestMappingHandlerMapping> mapping) {
        return () -> {
            RequestMappingHandlerMapping handlers = mapping.getIfAvailable();
            if (handlers == null || store.getIfAvailable() != null) {
                return;
            }
            for (HandlerMethod method : handlers.getHandlerMethods().values()) {
                if (method.hasMethodAnnotation(Idempotent.class)) {
                    throw new IllegalStateException("@Idempotent on " + method + " needs a store. Add "
                            + "spring-boot-starter-data-redis, set " + STORE_PROPERTY + "=jdbc to use the "
                            + "database, provide an IdempotencyStore bean, or set " + STORE_PROPERTY
                            + "=memory for development with a single server");
                }
            }
        };
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = STORE_PROPERTY, havingValue = "memory")
    static class MemoryConfiguration {

        @Bean
        @ConditionalOnMissingBean(IdempotencyStore.class)
        MemoryIdempotencyStore webKitIdempotencyStore() {
            return new MemoryIdempotencyStore(System::nanoTime);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(RedisConnectionFactory.class)
    @ConditionalOnProperty(name = STORE_PROPERTY, havingValue = "redis", matchIfMissing = true)
    static class RedisConfiguration {

        @Bean
        @ConditionalOnMissingBean(IdempotencyStore.class)
        @ConditionalOnSingleCandidate(RedisConnectionFactory.class)
        RedisIdempotencyStore webKitIdempotencyStore(RedisConnectionFactory connectionFactory) {
            return new RedisIdempotencyStore(connectionFactory);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(JdbcTemplate.class)
    @ConditionalOnProperty(name = STORE_PROPERTY, havingValue = "jdbc")
    static class JdbcConfiguration {

        @Bean
        @ConditionalOnMissingBean(IdempotencyStore.class)
        @ConditionalOnSingleCandidate(DataSource.class)
        JdbcIdempotencyStore webKitIdempotencyStore(DataSource dataSource) {
            return new JdbcIdempotencyStore(dataSource, System::currentTimeMillis);
        }

        /** Runs after all beans are created, so that Flyway or Liquibase could create the table. */
        @Bean
        SmartInitializingSingleton webKitIdempotencyTableCheck(ObjectProvider<JdbcIdempotencyStore> store) {
            return () -> store.ifAvailable(JdbcIdempotencyStore::checkTable);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(GlobalOperationCustomizer.class)
    static class OpenApiConfiguration {

        @Bean
        GlobalOperationCustomizer webKitIdempotencyKeyCustomizer() {
            return new IdempotencyKeyCustomizer();
        }

        /** Only together with the other errors, which bring the schema. springdoc keeps the order of the beans. */
        @Bean
        @ConditionalOnBean(name = "webKitErrorResponsesCustomizer")
        GlobalOperationCustomizer webKitIdempotencyErrorsCustomizer() {
            return new IdempotencyErrorsCustomizer();
        }
    }
}
