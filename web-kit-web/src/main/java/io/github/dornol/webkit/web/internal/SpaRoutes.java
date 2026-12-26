package io.github.dornol.webkit.web.internal;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

/** Tells the addresses of pages within a single-page application from missing files and APIs. */
public final class SpaRoutes {

    public static final String INDEX = "index.html";

    private static final Logger log = LoggerFactory.getLogger(SpaRoutes.class);

    private final ExcludedPaths excludedPaths;
    private final @Nullable Resource location;

    /** Looks for the page once, like Spring Boot does for its welcome page. */
    public SpaRoutes(SpaProperties properties, String[] staticLocations, ResourceLoader loader) {
        this.excludedPaths = new ExcludedPaths(properties.excludePaths());
        this.location = find(staticLocations, loader);
        if (location == null) {
            // Often the frontend is not built during development and in tests, so this is not worth a failure.
            log.warn("{} is on, but there is no {} in {}", SpaProperties.ENABLED, INDEX, List.of(staticLocations));
        }
    }

    private static @Nullable Resource find(String[] staticLocations, ResourceLoader loader) {
        for (String name : staticLocations) {
            Resource location = loader.getResource(name);
            try {
                if (location.createRelative(INDEX).isReadable()) {
                    return location;
                }
            }
            catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }
        return null;
    }

    /** Returns the directory that has the page, or {@code null} if there is none. */
    public @Nullable Resource location() {
        return location;
    }

    /** Whether somebody opens a page. Scripts, styles and API calls do not ask for HTML. */
    public boolean contain(String method, String path, List<String> acceptHeaders) {
        return location != null && (method.equals("GET") || method.equals("HEAD"))
                && path.indexOf('.', path.lastIndexOf('/') + 1) < 0
                && HtmlPreference.isIn(acceptHeaders) && !excludedPaths.contain(path);
    }
}
