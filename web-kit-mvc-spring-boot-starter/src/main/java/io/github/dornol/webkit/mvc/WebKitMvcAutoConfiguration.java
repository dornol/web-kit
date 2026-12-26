package io.github.dornol.webkit.mvc;

import io.github.dornol.webkit.web.WebKitWebAutoConfiguration;
import io.github.dornol.webkit.web.internal.ErrorReports;
import io.github.dornol.webkit.web.internal.ExceptionTranslator;
import io.github.dornol.webkit.web.internal.HtmlPreference;
import io.github.dornol.webkit.web.internal.SecurityFilterExceptions;
import io.github.dornol.webkit.web.internal.TraceIdProperties;
import io.github.dornol.webkit.web.internal.ValidationErrors;
import io.github.dornol.webkit.web.internal.WebKitMessages;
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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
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
@AutoConfiguration(after = WebKitWebAutoConfiguration.class,
        before = {WebMvcAutoConfiguration.class, ErrorMvcAutoConfiguration.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
@EnableConfigurationProperties(TraceIdProperties.class)
public final class WebKitMvcAutoConfiguration {

    WebKitMvcAutoConfiguration() {
    }

    @Bean
    @ConditionalOnMissingBean(ResponseEntityExceptionHandler.class)
    WebKitExceptionHandler webKitExceptionHandler(ExceptionTranslator translator,
            ObjectProvider<SecurityFilterExceptions> securityFilterExceptions, WebKitMessages messages,
            ErrorRecorder recorder, HtmlErrors htmlErrors) {
        return new WebKitExceptionHandler(translator, securityFilterExceptions.getIfAvailable(),
                new ValidationErrors(messages), recorder, htmlErrors);
    }

    @Bean
    HtmlErrors webKitHtmlErrors(Environment environment) {
        return new HtmlErrors(environment.getProperty(HtmlPreference.PROPERTY, Boolean.class, false));
    }

    @Bean
    ErrorRecorder webKitErrorRecorder(ErrorReports reports) {
        return new ErrorRecorder(reports);
    }

    @Bean
    @ConditionalOnMissingBean(value = ErrorController.class, search = SearchStrategy.CURRENT)
    ProblemErrorController webKitErrorController(ObjectProvider<ErrorAttributes> errorAttributes,
            WebProperties properties, ObjectProvider<ErrorViewResolver> viewResolvers,
            ExceptionTranslator translator, WebKitMessages messages, ErrorRecorder recorder, HtmlErrors htmlErrors) {
        return new ProblemErrorController(errorAttributes.getIfAvailable(DefaultErrorAttributes::new),
                properties.getError(), viewResolvers.orderedStream().toList(), translator, messages, recorder,
                htmlErrors);
    }

    @Bean
    FilterRegistrationBean<TraceIdFilter> webKitTraceIdFilter(TraceIdProperties properties) {
        FilterRegistrationBean<TraceIdFilter> registration =
                new FilterRegistrationBean<>(new TraceIdFilter(properties.headerName()));
        registration.setOrder(TraceIdFilter.ORDER);
        return registration;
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
