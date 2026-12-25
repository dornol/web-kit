package io.github.dornol.webkit.mvc;

import jakarta.validation.ConstraintViolationException;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Auto-configuration that unifies the error responses of a Spring MVC application.
 *
 * <p>Set {@code web-kit.enabled=false} to turn it off. The exception handler also backs off when the application has
 * its own {@link ResponseEntityExceptionHandler} bean.
 */
@AutoConfiguration(before = WebMvcAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
public final class WebKitMvcAutoConfiguration {

    WebKitMvcAutoConfiguration() {
    }

    @Bean
    @ConditionalOnMissingBean(ResponseEntityExceptionHandler.class)
    WebKitExceptionHandler webKitExceptionHandler(
            ObjectProvider<ExceptionMapper> mappers,
            ObjectProvider<SecurityFilterExceptions> securityFilterExceptions, WebKitMessages messages) {
        return new WebKitExceptionHandler(
                mappers.orderedStream().toList(), securityFilterExceptions.getIfAvailable(), messages);
    }

    /** The application context is the message source that uses the messages of the application. */
    @Bean
    WebKitMessages webKitMessages(ApplicationContext context) {
        return new WebKitMessages(context);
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
    @ConditionalOnClass(AccessDeniedException.class)
    static class SecurityConfiguration {

        /** Leaves these to the security filter chain, which knows the entry point and the access denied handler. */
        @Bean
        SecurityFilterExceptions webKitSecurityFilterExceptions() {
            return new SecurityFilterExceptions(Set.of(AccessDeniedException.class, AuthenticationException.class));
        }
    }
}
