package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.internal.RequestLog;
import io.github.dornol.webkit.web.internal.RequestLoggingProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Auto-configuration for request logging. Set {@code web-kit.request-logging.enabled=true} to turn it on.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
@ConditionalOnBooleanProperty(name = "web-kit.request-logging.enabled")
@EnableConfigurationProperties(RequestLoggingProperties.class)
public final class RequestLoggingAutoConfiguration {

    RequestLoggingAutoConfiguration() {
    }

    @Bean
    RequestLoggingHandler webKitRequestLoggingHandler(RequestLoggingProperties properties) {
        return new RequestLoggingHandler(new RequestLog(properties));
    }

    @Bean
    @ConditionalOnBooleanProperty(name = "web-kit.request-logging.include-user")
    UserNameFilter webKitUserNameFilter() {
        return new UserNameFilter(Exchanges.USER_ATTRIBUTE);
    }
}
