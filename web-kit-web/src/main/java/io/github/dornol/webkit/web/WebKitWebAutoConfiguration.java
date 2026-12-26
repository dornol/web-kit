package io.github.dornol.webkit.web;

import io.github.dornol.webkit.web.internal.AlertThrottle;
import io.github.dornol.webkit.web.internal.ConstraintViolationMapper;
import io.github.dornol.webkit.web.internal.DataAccessExceptionMapper;
import io.github.dornol.webkit.web.internal.ErrorMetrics;
import io.github.dornol.webkit.web.internal.ErrorReports;
import io.github.dornol.webkit.web.internal.ExceptionMapper;
import io.github.dornol.webkit.web.internal.ExceptionTranslator;
import io.github.dornol.webkit.web.internal.SecurityFilterExceptions;
import io.github.dornol.webkit.web.internal.UnknownPropertyMapper;
import io.github.dornol.webkit.web.internal.WebClientErrors;
import io.github.dornol.webkit.web.internal.WebKitMessages;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.validation.ConstraintViolationException;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.reactive.function.client.WebClientException;

/** Auto-configuration for the part of the error handling that Spring MVC and WebFlux share. */
@AutoConfiguration
@ConditionalOnWebApplication
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
public final class WebKitWebAutoConfiguration {

    WebKitWebAutoConfiguration() {
    }

    /** The application context is the message source that uses the messages of the application. */
    @Bean
    WebKitMessages webKitMessages(ApplicationContext context) {
        return new WebKitMessages(context);
    }

    @Bean
    ExceptionTranslator webKitExceptionTranslator(ObjectProvider<ErrorCodeMapper> applicationMappers,
            ObjectProvider<ExceptionMapper> mappers, WebKitMessages messages) {
        return new ExceptionTranslator(applicationMappers, mappers.orderedStream().toList(), messages);
    }

    @Bean
    ErrorReports webKitErrorReports(ObjectProvider<ErrorReporter> reporters, ObjectProvider<ErrorMetrics> metrics,
            Environment environment) {
        return new ErrorReports(reporters, metrics.getIfAvailable(), AlertThrottle.interval(environment));
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(ConstraintViolationException.class)
    static class ValidationConfiguration {

        @Bean
        ConstraintViolationMapper webKitConstraintViolationMapper(WebKitMessages messages) {
            return new ConstraintViolationMapper(messages);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(DataIntegrityViolationException.class)
    static class DataAccessConfiguration {

        @Bean
        DataAccessExceptionMapper webKitDataAccessExceptionMapper(WebKitMessages messages) {
            return new DataAccessExceptionMapper(messages);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(PropertyReferenceException.class)
    static class SpringDataConfiguration {

        @Bean
        UnknownPropertyMapper webKitUnknownPropertyMapper(WebKitMessages messages) {
            return new UnknownPropertyMapper(messages);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(WebClientException.class)
    static class WebClientConfiguration {

        @Bean
        WebClientErrors webKitWebClientErrors() {
            return new WebClientErrors();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(MeterRegistry.class)
    static class MetricsConfiguration {

        @Bean
        ErrorMetrics webKitErrorMetrics(ObjectProvider<MeterRegistry> registry) {
            return new ErrorMetrics(registry);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(AccessDeniedException.class)
    static class SecurityConfiguration {

        /** Leaves these to the security filter chain, which knows the entry point and the access denied handler. */
        @Bean
        SecurityFilterExceptions webKitSecurityFilterExceptions() {
            return new SecurityFilterExceptions(Set.of(AccessDeniedException.class, AuthenticationException.class));
        }
    }
}
