package io.github.dornol.webkit.mvc;

import io.github.dornol.webkit.web.internal.Problems;
import io.github.dornol.webkit.web.internal.WebKitMessages;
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
    private final ErrorRecorder recorder;
    private final HtmlErrors htmlErrors;

    /** The suppliers are asked per request, since the security filter chain is created before Spring MVC. */
    ProblemResponseWriter(WebKitMessages messages, Supplier<List<HttpMessageConverter<?>>> converters,
            Supplier<@Nullable LocaleResolver> localeResolver, ErrorRecorder recorder,
            HtmlErrors htmlErrors) {
        this.messages = messages;
        this.converters = converters;
        this.localeResolver = localeResolver;
        this.recorder = recorder;
        this.htmlErrors = htmlErrors;
    }

    void write(HttpServletRequest request, HttpServletResponse response, HttpStatusCode status,
            Exception exception) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setDetail(detail(request, status));
        RequestProblems.complete(problem, status, request);
        recorder.record(request, status.value(), Problems.code(problem, status), exception);

        if (htmlErrors.isWantedBy(request)) {
            htmlErrors.send(request, response, problem);
            return;
        }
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
    private @Nullable String detail(HttpServletRequest request, HttpStatusCode status) {
        LocaleContext previous = LocaleContextHolder.getLocaleContext();
        LocaleResolver resolver = localeResolver.get();
        try {
            if (resolver != null) {
                LocaleContextHolder.setLocale(resolver.resolveLocale(request));
            }
            return Problems.fixedDetail(status, messages);
        }
        finally {
            LocaleContextHolder.setLocaleContext(previous);
        }
    }
}
