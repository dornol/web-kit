package io.github.dornol.webkit.mvc.audit;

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
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Auto-configuration that makes {@link Audited} work with Spring MVC. It is active when the application has an
 * {@link AuditWriter} bean.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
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
    static class WriterConfiguration implements WebMvcConfigurer {

        @Bean
        FilterRegistrationBean<AuditFilter> webKitAuditFilter(AuditLog log) {
            FilterRegistrationBean<AuditFilter> registration = new FilterRegistrationBean<>(new AuditFilter(log));
            registration.setOrder(AuditFilter.ORDER);
            return registration;
        }

        /** Comes first, so that requests which another interceptor rejects are recorded, too. */
        @Override
        public void addInterceptors(InterceptorRegistry registry) {
            registry.addInterceptor(new AuditFilter.Interceptor()).order(Ordered.HIGHEST_PRECEDENCE);
        }
    }
}
