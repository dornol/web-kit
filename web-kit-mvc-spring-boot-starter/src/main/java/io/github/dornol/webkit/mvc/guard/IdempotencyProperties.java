package io.github.dornol.webkit.mvc.guard;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for idempotent requests.
 *
 * @param ttl how long responses are kept
 * @param inProgressTtl after which time a request without a result counts as lost and may be repeated
 */
@ConfigurationProperties("web-kit.guard.idempotency")
record IdempotencyProperties(@DefaultValue("24h") Duration ttl, @DefaultValue("5m") Duration inProgressTtl) {

    IdempotencyProperties {
        if (ttl.toMillis() <= 0 || inProgressTtl.toMillis() <= 0) {
            throw new IllegalArgumentException("ttl and in-progress-ttl have to be positive");
        }
    }
}
