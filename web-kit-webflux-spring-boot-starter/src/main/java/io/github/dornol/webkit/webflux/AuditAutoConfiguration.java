package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.audit.AuditWriter;
import io.github.dornol.webkit.web.audit.Audited;
import io.github.dornol.webkit.web.internal.AuditLog;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.result.method.annotation.RequestMappingHandlerMapping;

/**
 * Auto-configuration that makes {@link Audited} work with Spring WebFlux. It is active when the application has an
 * {@link AuditWriter} bean.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
public final class AuditAutoConfiguration {

    AuditAutoConfiguration() {
    }

    @Bean
    AuditLog webKitAuditLog(ObjectProvider<AuditWriter> writers) {
        return new AuditLog(writers);
    }

    @Bean
    SmartInitializingSingleton webKitAuditCheck(AuditLog log,
            @Qualifier("requestMappingHandlerMapping") ObjectProvider<RequestMappingHandlerMapping> mapping) {
        return () -> mapping.ifAvailable(handlers -> log.check(handlers.getHandlerMethods().values()));
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnBean(AuditWriter.class)
    static class WriterConfiguration {

        @Bean
        AuditHandler webKitAuditHandler(AuditLog log) {
            return new AuditHandler(log);
        }

        @Bean
        UserNameFilter webKitAuditUserNameFilter() {
            return new UserNameFilter(AuditHandler.USER_ATTRIBUTE);
        }
    }
}
