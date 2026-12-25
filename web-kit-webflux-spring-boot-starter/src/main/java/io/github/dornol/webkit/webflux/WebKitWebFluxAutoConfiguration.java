package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.WebKitWebAutoConfiguration;
import io.github.dornol.webkit.web.internal.ErrorReports;
import io.github.dornol.webkit.web.internal.ExceptionTranslator;
import io.github.dornol.webkit.web.internal.HtmlPreference;
import io.github.dornol.webkit.web.internal.TraceIdProperties;
import io.github.dornol.webkit.web.internal.ValidationErrors;
import io.github.dornol.webkit.web.internal.WebKitMessages;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.SearchStrategy;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webflux.autoconfigure.WebFluxAutoConfiguration;
import org.springframework.boot.webflux.autoconfigure.error.ErrorWebFluxAutoConfiguration;
import org.springframework.boot.webflux.error.DefaultErrorAttributes;
import org.springframework.boot.webflux.error.ErrorAttributes;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.security.oauth2.server.resource.web.access.server.BearerTokenServerAccessDeniedHandler;
import org.springframework.security.oauth2.server.resource.web.server.BearerTokenServerAuthenticationEntryPoint;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.web.reactive.result.view.ViewResolver;

/**
 * Auto-configuration that unifies the error responses of a Spring WebFlux application.
 *
 * <p>Set {@code web-kit.enabled=false} to turn it off. The exception handler also backs off when the application has
 * its own {@link ErrorWebExceptionHandler} bean.
 */
@AutoConfiguration(after = WebKitWebAutoConfiguration.class,
        before = {WebFluxAutoConfiguration.class, ErrorWebFluxAutoConfiguration.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
@EnableConfigurationProperties({TraceIdProperties.class, WebProperties.class})
public final class WebKitWebFluxAutoConfiguration {

    WebKitWebFluxAutoConfiguration() {
    }

    @Bean
    @ConditionalOnMissingBean(value = ErrorWebExceptionHandler.class, search = SearchStrategy.CURRENT)
    WebKitExceptionHandler webKitExceptionHandler(ExceptionTranslator translator, WebKitMessages messages,
            ApplicationContext context, ErrorRecorder recorder, ProblemRenderer renderer) {
        return new WebKitExceptionHandler(translator, new ValidationErrors(messages), context, recorder, renderer);
    }

    @Bean
    ProblemRenderer webKitProblemRenderer(ObjectProvider<ErrorAttributes> errorAttributes, WebProperties properties,
            ApplicationContext context, ServerCodecConfigurer codecs, ObjectProvider<ViewResolver> viewResolvers,
            Environment environment) {
        return new ProblemRenderer(errorAttributes.getIfAvailable(DefaultErrorAttributes::new), properties, context,
                codecs, viewResolvers.orderedStream().toList(),
                environment.getProperty(HtmlPreference.PROPERTY, Boolean.class, false));
    }

    @Bean
    ErrorRecorder webKitErrorRecorder(ErrorReports reports) {
        return new ErrorRecorder(reports);
    }

    @Bean
    TraceIdFilter webKitTraceIdFilter(TraceIdProperties properties) {
        return new TraceIdFilter(properties.headerName());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(ServerAuthenticationEntryPoint.class)
    static class SecurityWebConfiguration {

        @Bean
        ProblemResponseWriter webKitProblemResponseWriter(
                WebKitMessages messages, ErrorRecorder recorder, ProblemRenderer renderer) {
            return new ProblemResponseWriter(messages, recorder, renderer);
        }

        @Bean
        @ConditionalOnMissingBean(ServerAuthenticationEntryPoint.class)
        ProblemAuthenticationEntryPoint webKitAuthenticationEntryPoint(
                ProblemResponseWriter writer, ObjectProvider<SecurityDelegates> delegates) {
            SecurityDelegates found = delegates.getIfAvailable();
            return new ProblemAuthenticationEntryPoint(writer, found != null ? found.entryPoint() : null);
        }

        @Bean
        @ConditionalOnMissingBean(ServerAccessDeniedHandler.class)
        ProblemAccessDeniedHandler webKitAccessDeniedHandler(
                ProblemResponseWriter writer, ObjectProvider<SecurityDelegates> delegates) {
            SecurityDelegates found = delegates.getIfAvailable();
            return new ProblemAccessDeniedHandler(writer, found != null ? found.accessDeniedHandler() : null);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(BearerTokenServerAuthenticationEntryPoint.class)
    static class ResourceServerConfiguration {

        @Bean
        SecurityDelegates webKitBearerTokenDelegates() {
            return new SecurityDelegates(
                    new BearerTokenServerAuthenticationEntryPoint(), new BearerTokenServerAccessDeniedHandler());
        }
    }
}
