package io.github.dornol.webkit.mvc.logging;

import io.github.dornol.webkit.web.internal.RequestLog;
import io.github.dornol.webkit.web.internal.RequestLoggingProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Auto-configuration for request logging. Set {@code web-kit.request-logging.enabled=true} to turn it on.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
@ConditionalOnBooleanProperty(name = "web-kit.request-logging.enabled")
@EnableConfigurationProperties(RequestLoggingProperties.class)
public final class RequestLoggingAutoConfiguration {

    RequestLoggingAutoConfiguration() {
    }

    @Bean
    FilterRegistrationBean<RequestLoggingFilter> webKitRequestLoggingFilter(RequestLoggingProperties properties) {
        FilterRegistrationBean<RequestLoggingFilter> registration =
                new FilterRegistrationBean<>(new RequestLoggingFilter(new RequestLog(properties)));
        registration.setOrder(RequestLoggingFilter.ORDER);
        return registration;
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnBooleanProperty(name = "web-kit.request-logging.include-user")
    static class UserConfiguration implements WebMvcConfigurer {

        @Override
        public void addInterceptors(InterceptorRegistry registry) {
            registry.addInterceptor(new UserNameInterceptor());
        }
    }
}
