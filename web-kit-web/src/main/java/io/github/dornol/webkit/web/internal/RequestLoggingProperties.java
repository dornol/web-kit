package io.github.dornol.webkit.web.internal;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for request logging.
 *
 * @param excludePaths path patterns that are not logged
 * @param slowThreshold requests that take longer are logged as warnings
 * @param includeQuery whether to log the query string
 * @param maskedParams query parameters to mask in addition to the built-in ones
 * @param includeUser whether to log the name of the authenticated user
 */
@ConfigurationProperties("web-kit.request-logging")
public record RequestLoggingProperties(
        @DefaultValue("/actuator/**") List<String> excludePaths,
        @DefaultValue("1s") Duration slowThreshold,
        @DefaultValue("false") boolean includeQuery,
        @DefaultValue List<String> maskedParams,
        @DefaultValue("false") boolean includeUser) {
}
