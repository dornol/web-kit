package io.github.dornol.webkit.web.logging;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.boot.restclient.RestTemplateCustomizer;
import org.springframework.boot.webclient.WebClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Auto-configuration for logging calls to other servers. Set {@code web-kit.client-logging.enabled=true} to turn it on.
 * It covers clients that are created with the builders of Spring Boot.
 */
@AutoConfiguration
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
@ConditionalOnBooleanProperty(name = "web-kit.client-logging.enabled")
@EnableConfigurationProperties(ClientLoggingProperties.class)
public final class ClientLoggingAutoConfiguration {

    ClientLoggingAutoConfiguration() {
    }

    @Bean
    ClientLog webKitClientLog(ClientLoggingProperties properties) {
        return new ClientLog(properties);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(RestClientCustomizer.class)
    static class RestClientConfiguration {

        @Bean
        RestClientCustomizer webKitRestClientLogging(ClientLog log) {
            return builder -> builder.requestInterceptor(new ClientLoggingInterceptor(log));
        }

        @Bean
        RestTemplateCustomizer webKitRestTemplateLogging(ClientLog log) {
            return template -> template.getInterceptors().add(new ClientLoggingInterceptor(log));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(WebClientCustomizer.class)
    static class WebClientConfiguration {

        @Bean
        WebClientCustomizer webKitWebClientLogging(ClientLog log) {
            return builder -> builder.filter(new ClientLoggingFilter(log));
        }
    }
}
