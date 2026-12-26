package io.github.dornol.webkit.web.internal;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for single-page applications.
 *
 * @param excludePaths path patterns that never get the page
 */
@ConfigurationProperties("web-kit.spa")
public record SpaProperties(@DefaultValue({"/api/**", "/actuator/**"}) List<String> excludePaths) {

    public static final String ENABLED = "web-kit.spa.enabled";
}
