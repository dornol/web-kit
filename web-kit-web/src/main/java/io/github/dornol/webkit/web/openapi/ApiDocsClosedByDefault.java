package io.github.dornol.webkit.web.openapi;

import java.util.Map;
import org.apache.commons.logging.Log;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.ClassUtils;

/**
 * Turns the API document off unless the application has decided. springdoc serves it to everyone by default, and the
 * Swagger UI with it.
 */
final class ApiDocsClosedByDefault implements EnvironmentPostProcessor, Ordered {

    static final String PROPERTY = "springdoc.api-docs.enabled";

    private static final String SPRINGDOC_CLASS = "org.springdoc.core.customizers.OperationCustomizer";

    private final Log logger;

    ApiDocsClosedByDefault(DeferredLogFactory logFactory) {
        this.logger = logFactory.getLog(ApiDocsClosedByDefault.class);
    }

    /** Runs after the configuration files have been loaded. */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.containsProperty(PROPERTY)
                || !environment.getProperty("web-kit.enabled", Boolean.class, true)
                || !ClassUtils.isPresent(SPRINGDOC_CLASS, application.getClassLoader())) {
            return;
        }
        environment.getPropertySources().addLast(new MapPropertySource("web-kit-openapi", Map.of(PROPERTY, false)));
        logger.info("web-kit keeps the OpenAPI document and the Swagger UI closed. Set " + PROPERTY
                + "=true to open them, or false to hide this message");
    }
}
