package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.internal.HtmlPreference;
import io.github.dornol.webkit.web.internal.Problems;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.web.error.ErrorAttributeOptions;
import org.springframework.boot.webflux.autoconfigure.error.DefaultErrorWebExceptionHandler;
import org.springframework.boot.webflux.error.ErrorAttributes;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.reactive.result.view.ViewResolver;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Writes problems, either as JSON with the encoder of the application or as its error page. */
final class ProblemRenderer {

    private static final String PROBLEM_ATTRIBUTE = ProblemRenderer.class.getName();

    private final Pages pages;

    ProblemRenderer(ErrorAttributes errorAttributes, WebProperties properties, ApplicationContext context,
            ServerCodecConfigurer codecs, List<ViewResolver> viewResolvers, boolean htmlEnabled) {
        this.pages = new Pages(errorAttributes, properties, context, htmlEnabled);
        pages.setMessageReaders(codecs.getReaders());
        pages.setMessageWriters(codecs.getWriters());
        pages.setViewResolvers(viewResolvers);
    }

    Mono<Void> render(ServerWebExchange exchange, ProblemDetail problem, HttpStatusCode status, HttpHeaders headers,
            Throwable exception) {
        Problems.complete(problem, status, Exchanges.path(exchange), Exchanges.traceId(exchange));
        problem.setStatus(status.value());
        HttpHeaders target = exchange.getResponse().getHeaders();
        // They may belong to the response that could not be completed.
        target.clearContentHeaders();
        headers.forEach(target::put);
        exchange.getAttributes().put(PROBLEM_ATTRIBUTE, problem);
        return pages.handle(exchange, exception);
    }

    /** Not a bean, because the one that Spring Boot looks for is {@link WebKitExceptionHandler}. */
    private static final class Pages extends DefaultErrorWebExceptionHandler {

        private final boolean htmlEnabled;

        Pages(ErrorAttributes errorAttributes, WebProperties properties, ApplicationContext context,
                boolean htmlEnabled) {
            super(errorAttributes, properties.getResources(), properties.getError(), context);
            this.htmlEnabled = htmlEnabled;
        }

        @Override
        protected RouterFunction<ServerResponse> getRoutingFunction(ErrorAttributes errorAttributes) {
            return RouterFunctions.route(RequestPredicates.all(), request -> htmlEnabled
                    && HtmlPreference.isIn(request.exchange().getRequest().getHeaders().getOrEmpty(HttpHeaders.ACCEPT))
                    // Without any page, not even the one of Spring Boot, there is still the JSON.
                    ? renderErrorView(request).onErrorResume(ex -> ex == getError(request), ex -> json(request))
                    : json(request));
        }

        private static Mono<ServerResponse> json(ServerRequest request) {
            ProblemDetail problem = problem(request);
            return ServerResponse.status(problem.getStatus())
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).bodyValue(problem);
        }

        private static ProblemDetail problem(ServerRequest request) {
            return (ProblemDetail) request.exchange().getRequiredAttribute(PROBLEM_ATTRIBUTE);
        }

        /** Adds the fields of the problem to the model of the page. Data of the exception never replaces others. */
        @Override
        protected Map<String, @Nullable Object> getErrorAttributes(
                ServerRequest request, ErrorAttributeOptions options) {
            Map<String, @Nullable Object> model = new LinkedHashMap<>(super.getErrorAttributes(request, options));
            ProblemDetail problem = problem(request);
            model.put("status", problem.getStatus());
            model.put("error", problem.getTitle());
            model.put("detail", problem.getDetail());
            if (problem.getProperties() != null) {
                problem.getProperties().forEach(model::putIfAbsent);
            }
            return model;
        }

        /** It has been logged already. */
        @Override
        protected void logError(ServerRequest request, ServerResponse response, Throwable throwable) {
        }
    }
}
