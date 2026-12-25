package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.guard.IdempotencyStoreAutoConfiguration;
import io.github.dornol.webkit.web.internal.IdempotencyGuard;
import io.github.dornol.webkit.web.internal.SecurityFilterExceptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.util.unit.DataSize;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.reactive.result.method.annotation.RequestMappingHandlerAdapter;
import org.springframework.web.reactive.result.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.server.WebExceptionHandler;

/** Auto-configuration that makes {@link Idempotent} work with Spring WebFlux. */
@AutoConfiguration(after = {IdempotencyStoreAutoConfiguration.class, WebKitWebFluxAutoConfiguration.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
public final class IdempotencyAutoConfiguration {

    /** What WebFlux uses for both limits. */
    private static final DataSize DEFAULT_LIMIT = DataSize.ofKilobytes(256);

    IdempotencyAutoConfiguration() {
    }

    @Bean
    IdempotencyFilter webKitIdempotencyFilter(IdempotencyGuard guard,
            ObjectProvider<WebExceptionHandler> exceptionHandlers,
            ObjectProvider<SecurityFilterExceptions> securityExceptions) {
        return new IdempotencyFilter(guard, exceptionHandlers, securityExceptions.getIfAvailable());
    }

    @Bean
    IdempotentHandlerAdapter webKitIdempotentHandlerAdapter(IdempotencyGuard guard, Environment environment,
            @Qualifier("requestMappingHandlerAdapter") ObjectProvider<RequestMappingHandlerAdapter> adapter) {
        RequestFingerprint fingerprint = new RequestFingerprint(
                limit(environment, "spring.http.codecs.max-in-memory-size"),
                limit(environment, "spring.webflux.multipart.max-in-memory-size"));
        return new IdempotentHandlerAdapter(guard, fingerprint, adapter);
    }

    private static int limit(Environment environment, String property) {
        return (int) environment.getProperty(property, DataSize.class, DEFAULT_LIMIT).toBytes();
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
