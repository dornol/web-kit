package io.github.dornol.webkit.web.internal;

import java.util.List;
import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/** The path patterns of a setting. */
final class ExcludedPaths {

    private final List<PathPattern> patterns;

    ExcludedPaths(List<String> patterns) {
        this.patterns = patterns.stream().map(PathPatternParser.defaultInstance::parse).toList();
    }

    boolean contain(String path) {
        try {
            PathContainer container = PathContainer.parsePath(path);
            return patterns.stream().anyMatch(pattern -> pattern.matches(container));
        }
        catch (IllegalArgumentException ex) {
            // Not decodable, so it cannot be one of the excluded paths.
            return false;
        }
    }
}
