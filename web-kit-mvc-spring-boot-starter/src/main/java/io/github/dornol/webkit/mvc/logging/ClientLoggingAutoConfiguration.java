package io.github.dornol.webkit.mvc.logging;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.boot.restclient.RestTemplateCustomizer;
import org.springframework.context.annotation.Bean;

/**
 * Auto-configuration for logging calls to other servers. Set {@code web-kit.client-logging.enabled=true} to turn it on.
 * It covers clients that are created with the builders of Spring Boot.
 */
@AutoConfiguration
@ConditionalOnClass(RestClientCustomizer.class)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
@ConditionalOnBooleanProperty(name = "web-kit.client-logging.enabled")
@EnableConfigurationProperties(ClientLoggingProperties.class)
public final class ClientLoggingAutoConfiguration {

    ClientLoggingAutoConfiguration() {
    }

    @Bean
    RestClientCustomizer webKitRestClientLogging(ClientLoggingProperties properties) {
        return builder -> builder.requestInterceptor(new ClientLoggingInterceptor(properties));
    }

    @Bean
    RestTemplateCustomizer webKitRestTemplateLogging(ClientLoggingProperties properties) {
        return template -> template.getInterceptors().add(new ClientLoggingInterceptor(properties));
    }
}
