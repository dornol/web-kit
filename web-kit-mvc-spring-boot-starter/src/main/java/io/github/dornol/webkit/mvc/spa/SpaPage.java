package io.github.dornol.webkit.mvc.spa;

import io.github.dornol.webkit.web.internal.SpaRoutes;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collections;
import org.jspecify.annotations.Nullable;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.web.HttpRequestHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

/**
 * Answers with the page of the single-page application where nothing else has been found. It waits for the exception,
 * because only then all controllers and files of the application have had their chance.
 */
final class SpaPage implements HttpRequestHandler, HandlerExceptionResolver, Ordered {

    private final SpaRoutes routes;
    private final ResourceHttpRequestHandler files;

    SpaPage(SpaRoutes routes, ResourceHttpRequestHandler files) {
        this.routes = routes;
        this.files = files;
    }

    /** Before the exception handlers, for which this would be an error. */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    @Override
    public @Nullable ModelAndView resolveException(
            HttpServletRequest request, HttpServletResponse response, @Nullable Object handler, Exception ex) {
        if (!(ex instanceof NoResourceFoundException) && !(ex instanceof NoHandlerFoundException)) {
            return null;
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!routes.contain(request.getMethod(), path, Collections.list(request.getHeaders(HttpHeaders.ACCEPT)))) {
            return null;
        }
        try {
            handleRequest(request, response);
            return new ModelAndView();
        }
        catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        catch (ServletException failure) {
            throw new IllegalStateException(failure);
        }
    }

    @Override
    public void handleRequest(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        request.setAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE, SpaRoutes.INDEX);
        files.handleRequest(request, response);
    }
}
