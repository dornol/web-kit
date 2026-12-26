package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.internal.SpaProperties;
import io.github.dornol.webkit.web.internal.SpaRoutes;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webflux.autoconfigure.WebFluxAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.ResourceLoader;
import org.springframework.http.CacheControl;
import org.springframework.web.reactive.handler.SimpleUrlHandlerMapping;
import org.springframework.web.reactive.resource.ResourceWebHandler;

/** Auto-configuration for single-page applications. Set {@code web-kit.spa.enabled=true} to turn it on. */
@AutoConfiguration(before = WebFluxAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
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
    ResourceWebHandler webKitSpaFiles(SpaRoutes routes) {
        ResourceWebHandler files = new ResourceWebHandler();
        files.setLocations(routes.location() != null ? List.of(routes.location()) : List.of());
        files.setCacheControl(CacheControl.noCache());
        return files;
    }

    @Bean
    SpaPage webKitSpaPage(SpaRoutes routes, ResourceWebHandler webKitSpaFiles) {
        return new SpaPage(routes, webKitSpaFiles);
    }

    /**
     * Comes after the controllers and before the static files, which may be cached. The welcome page of Spring Boot has
     * the same order, but is registered later.
     */
    @Bean
    SimpleUrlHandlerMapping webKitSpaMapping(SpaRoutes routes, SpaPage page) {
        return new SimpleUrlHandlerMapping(
                routes.location() != null ? Map.of("/", page, "/" + SpaRoutes.INDEX, page) : Map.of(), 1);
    }
}
