package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.internal.SpaRoutes;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.reactive.resource.NoResourceFoundException;
import org.springframework.web.reactive.resource.ResourceWebHandler;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.server.WebHandler;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Mono;

/**
 * Answers with the page of the single-page application where nothing else has been found. It waits for the exception,
 * because only then all controllers and files of the application have had their chance.
 */
final class SpaPage implements WebHandler, WebFilter, Ordered {

    private static final PathPattern INDEX_PATTERN =
            PathPatternParser.defaultInstance.parse("/" + SpaRoutes.INDEX);

    private final SpaRoutes routes;
    private final ResourceWebHandler files;

    SpaPage(SpaRoutes routes, ResourceWebHandler files) {
        this.routes = routes;
        this.files = files;
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return chain.filter(exchange).onErrorResume(
                ex -> isNotFound(ex, exchange) && isRoute(exchange.getRequest()), ex -> handle(exchange));
    }

    /** A controller may throw the same exception as Spring does if there is no handler at all. */
    private static boolean isNotFound(Throwable ex, ServerWebExchange exchange) {
        return ex instanceof NoResourceFoundException
                || ex instanceof ResponseStatusException response && response.getStatusCode() == HttpStatus.NOT_FOUND
                && exchange.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) == null;
    }

    private boolean isRoute(ServerHttpRequest request) {
        return routes.contain(request.getMethod().name(), request.getPath().pathWithinApplication().value(),
                request.getHeaders().getOrEmpty(HttpHeaders.ACCEPT));
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange) {
        // The handler takes the path of the file from here.
        exchange.getAttributes().put(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, INDEX_PATTERN);
        return files.handle(exchange);
    }
}
