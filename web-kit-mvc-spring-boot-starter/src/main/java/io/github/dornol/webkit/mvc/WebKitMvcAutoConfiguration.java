package io.github.dornol.webkit.mvc;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.validation.ConstraintViolationException;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.SearchStrategy;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.error.ErrorMvcAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.error.ErrorViewResolver;
import org.springframework.boot.webmvc.error.DefaultErrorAttributes;
import org.springframework.boot.webmvc.error.ErrorAttributes;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Auto-configuration that unifies the error responses of a Spring MVC application.
 *
 * <p>Set {@code web-kit.enabled=false} to turn it off. The exception handler also backs off when the application has
 * its own {@link ResponseEntityExceptionHandler} bean.
 */
@AutoConfiguration(before = {WebMvcAutoConfiguration.class, ErrorMvcAutoConfiguration.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
@EnableConfigurationProperties(TraceIdProperties.class)
public final class WebKitMvcAutoConfiguration {

    WebKitMvcAutoConfiguration() {
    }

    @Bean
    @ConditionalOnMissingBean(ResponseEntityExceptionHandler.class)
    WebKitExceptionHandler webKitExceptionHandler(
            ObjectProvider<ExceptionMapper> mappers,
            ObjectProvider<SecurityFilterExceptions> securityFilterExceptions, WebKitMessages messages,
            ErrorRecorder recorder, HtmlErrors htmlErrors) {
        return new WebKitExceptionHandler(
                mappers.orderedStream().toList(), securityFilterExceptions.getIfAvailable(), messages,
                recorder, htmlErrors);
    }

    @Bean
    HtmlErrors webKitHtmlErrors(Environment environment) {
        return new HtmlErrors(environment.getProperty(HtmlErrors.PROPERTY, Boolean.class, false));
    }

    @Bean
    ErrorRecorder webKitErrorRecorder(ObjectProvider<ErrorReporter> reporters, ObjectProvider<ErrorMetrics> metrics) {
        return new ErrorRecorder(reporters, metrics.getIfAvailable());
    }

    /** The application context is the message source that uses the messages of the application. */
    @Bean
    WebKitMessages webKitMessages(ApplicationContext context) {
        return new WebKitMessages(context);
    }

    @Bean
    @ConditionalOnMissingBean(value = ErrorController.class, search = SearchStrategy.CURRENT)
    ProblemErrorController webKitErrorController(ObjectProvider<ErrorAttributes> errorAttributes,
            WebProperties properties, ObjectProvider<ErrorViewResolver> viewResolvers, WebKitMessages messages,
            ErrorRecorder recorder, HtmlErrors htmlErrors) {
        return new ProblemErrorController(errorAttributes.getIfAvailable(DefaultErrorAttributes::new),
                properties.getError(), viewResolvers.orderedStream().toList(), messages, recorder, htmlErrors);
    }

    @Bean
    FilterRegistrationBean<TraceIdFilter> webKitTraceIdFilter(TraceIdProperties properties) {
        FilterRegistrationBean<TraceIdFilter> registration =
                new FilterRegistrationBean<>(new TraceIdFilter(properties.headerName()));
        registration.setOrder(TraceIdFilter.ORDER);
        return registration;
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

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(AuthenticationEntryPoint.class)
    static class SecurityWebConfiguration {

        @Bean
        ProblemResponseWriter webKitProblemResponseWriter(WebKitMessages messages,
                @Qualifier("requestMappingHandlerAdapter") ObjectProvider<RequestMappingHandlerAdapter> adapter,
                @Qualifier(DispatcherServlet.LOCALE_RESOLVER_BEAN_NAME) ObjectProvider<LocaleResolver> resolver,
                ErrorRecorder recorder, HtmlErrors htmlErrors) {
            return new ProblemResponseWriter(
                    messages, () -> adapter.getObject().getMessageConverters(), resolver::getIfAvailable,
                    recorder, htmlErrors);
        }

        @Bean
        @ConditionalOnMissingBean(AuthenticationEntryPoint.class)
        ProblemAuthenticationEntryPoint webKitAuthenticationEntryPoint(
                ProblemResponseWriter writer, ObjectProvider<SecurityDelegates> delegates) {
            SecurityDelegates found = delegates.getIfAvailable();
            return new ProblemAuthenticationEntryPoint(writer, found != null ? found.entryPoint() : null);
        }

        @Bean
        @ConditionalOnMissingBean(AccessDeniedHandler.class)
        ProblemAccessDeniedHandler webKitAccessDeniedHandler(
                ProblemResponseWriter writer, ObjectProvider<SecurityDelegates> delegates) {
            SecurityDelegates found = delegates.getIfAvailable();
            return new ProblemAccessDeniedHandler(writer, found != null ? found.accessDeniedHandler() : null);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(BearerTokenAuthenticationEntryPoint.class)
    static class ResourceServerConfiguration {

        @Bean
        SecurityDelegates webKitBearerTokenDelegates() {
            return new SecurityDelegates(
                    new BearerTokenAuthenticationEntryPoint(), new BearerTokenAccessDeniedHandler());
        }
    }
}
