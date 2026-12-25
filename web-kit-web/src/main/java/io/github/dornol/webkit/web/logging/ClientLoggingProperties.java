package io.github.dornol.webkit.web.logging;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for logging calls to other servers.
 *
 * @param slowThreshold calls that take longer are logged as warnings
 * @param excludeHosts hosts whose calls are not logged, for example because the path contains a secret
 */
@ConfigurationProperties("web-kit.client-logging")
record ClientLoggingProperties(@DefaultValue("1s") Duration slowThreshold, @DefaultValue List<String> excludeHosts) {
}
