package io.github.dornol.webkit.mvc.spa;

import io.github.dornol.webkit.web.internal.SpaProperties;
import io.github.dornol.webkit.web.internal.SpaRoutes;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.io.ResourceLoader;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

/** Auto-configuration for single-page applications. Set {@code web-kit.spa.enabled=true} to turn it on. */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
@ConditionalOnBooleanProperty(name = SpaProperties.ENABLED)
@EnableConfigurationProperties({SpaProperties.class, WebProperties.class})
public final class SpaAutoConfiguration {

    SpaAutoConfiguration() {
    }

    @Bean
    SpaRoutes webKitSpaRoutes(SpaProperties properties, WebProperties webProperties, ResourceLoader loader) {
        return new SpaRoutes(properties, webProperties.getResources().getStaticLocations(), loader);
    }

    /** The page names the current files, so browsers must ask for it every time. */
    @Bean
    ResourceHttpRequestHandler webKitSpaFiles(SpaRoutes routes) {
        ResourceHttpRequestHandler files = new ResourceHttpRequestHandler();
        files.setLocations(routes.location() != null ? List.of(routes.location()) : List.of());
        files.setCacheControl(CacheControl.noCache());
        return files;
    }

    @Bean
    SpaPage webKitSpaPage(SpaRoutes routes, ResourceHttpRequestHandler webKitSpaFiles) {
        return new SpaPage(routes, webKitSpaFiles);
    }

    /** Comes just before the static files, which may be cached. The welcome page is a forward to this path as well. */
    @Bean
    SimpleUrlHandlerMapping webKitSpaMapping(SpaRoutes routes, SpaPage page) {
        return new SimpleUrlHandlerMapping(
                routes.location() != null ? Map.of("/" + SpaRoutes.INDEX, page) : Map.of(),
                Ordered.LOWEST_PRECEDENCE - 2);
    }
}
