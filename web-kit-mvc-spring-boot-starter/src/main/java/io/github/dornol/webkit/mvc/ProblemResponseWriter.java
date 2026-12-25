package io.github.dornol.webkit.mvc;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.servlet.LocaleResolver;

/**
 * Writes problem responses outside Spring MVC, in the same format and with the same JSON converter.
 *
 * <p>Applications only inject it, to create a {@link ProblemAuthenticationEntryPoint} or a
 * {@link ProblemAccessDeniedHandler} of their own.
 */
public final class ProblemResponseWriter {

    private final WebKitMessages messages;
    private final Supplier<List<HttpMessageConverter<?>>> converters;
    private final Supplier<@Nullable LocaleResolver> localeResolver;

    /** The suppliers are asked per request, since the security filter chain is created before Spring MVC. */
    ProblemResponseWriter(WebKitMessages messages, Supplier<List<HttpMessageConverter<?>>> converters,
            Supplier<@Nullable LocaleResolver> localeResolver) {
        this.messages = messages;
        this.converters = converters;
        this.localeResolver = localeResolver;
    }

    void write(HttpServletRequest request, HttpServletResponse response, HttpStatusCode status) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail(request, status));
        Problems.complete(problem, status, request);

        response.resetBuffer();
        response.setStatus(status.value());
        for (HttpMessageConverter<?> converter : converters.get()) {
            if (converter.canWrite(ProblemDetail.class, MediaType.APPLICATION_PROBLEM_JSON)) {
                @SuppressWarnings("unchecked")
                HttpMessageConverter<Object> target = (HttpMessageConverter<Object>) converter;
                ServletServerHttpResponse output = new ServletServerHttpResponse(response);
                target.write(problem, MediaType.APPLICATION_PROBLEM_JSON, output);
                output.flush();
                return;
            }
        }
    }

    /** Spring MVC has not set the locale yet, so ask the locale resolver of the application. */
    private String detail(HttpServletRequest request, HttpStatusCode status) {
        LocaleContext previous = LocaleContextHolder.getLocaleContext();
        LocaleResolver resolver = localeResolver.get();
        try {
            if (resolver != null) {
                LocaleContextHolder.setLocale(resolver.resolveLocale(request));
            }
            return messages.get(switch (status.value()) {
                case 401 -> WebKitMessages.UNAUTHORIZED;
                case 403 -> WebKitMessages.FORBIDDEN;
                default -> status.is4xxClientError() ? WebKitMessages.VALIDATION_FAILED : WebKitMessages.SERVER_ERROR;
            });
        }
        finally {
            LocaleContextHolder.setLocaleContext(previous);
        }
    }
}
