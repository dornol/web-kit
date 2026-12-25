package io.github.dornol.webkit.mvc;

import io.github.dornol.webkit.web.internal.ExceptionMapper;
import io.github.dornol.webkit.web.internal.ExceptionTranslator;
import io.github.dornol.webkit.web.internal.Problems;
import io.github.dornol.webkit.web.internal.SecurityFilterExceptions;
import io.github.dornol.webkit.web.internal.ValidationErrors;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import org.jspecify.annotations.Nullable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Answers every exception that reaches Spring MVC with a {@link ProblemDetail} that has a {@code code}, or with an
 * error page.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
class WebKitExceptionHandler extends ResponseEntityExceptionHandler {

    private final ExceptionTranslator translator;
    private final @Nullable SecurityFilterExceptions securityFilterExceptions;
    private final ValidationErrors validationErrors;
    private final ErrorRecorder recorder;
    private final HtmlErrors htmlErrors;

    WebKitExceptionHandler(ExceptionTranslator translator,
            @Nullable SecurityFilterExceptions securityFilterExceptions, ValidationErrors validationErrors,
            ErrorRecorder recorder, HtmlErrors htmlErrors) {
        this.translator = translator;
        this.securityFilterExceptions = securityFilterExceptions;
        this.validationErrors = validationErrors;
        this.recorder = recorder;
        this.htmlErrors = htmlErrors;
    }

    @ExceptionHandler(Exception.class)
    @Nullable ResponseEntity<Object> handleAnyException(Exception ex, WebRequest request) throws Exception {
        if (securityFilterExceptions != null && securityFilterExceptions.contains(ex)) {
            throw ex;
        }
        if (ex instanceof ErrorResponse response) {
            return handleExceptionInternal(ex, null, response.getHeaders(), response.getStatusCode(), request);
        }
        ExceptionMapper.Mapping mapping = translator.translate(ex);
        HttpStatusCode status = HttpStatusCode.valueOf(mapping.body().getStatus());
        return respond(ex, mapping.body(), new HttpHeaders(), status, request, mapping.logStackTrace());
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return handleExceptionInternal(ex, validationErrors.problem(ex.getBindingResult(), getMessageSource()),
                headers, status, request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        // A wrong return value is a server bug; Spring reports it as 500.
        ProblemDetail body = ex.isForReturnValue() ? null : validationErrors.problem(ex, getMessageSource());
        return handleExceptionInternal(ex, body, headers, status, request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(
            Exception ex, @Nullable Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respond(ex, body, headers, status, request, false);
    }

    private @Nullable ResponseEntity<Object> respond(Exception ex, @Nullable Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request, boolean logStackTrace) {
        if (body == null && ex instanceof ErrorResponse response) {
            body = response.updateAndGetBody(getMessageSource(), LocaleContextHolder.getLocale());
        }
        translator.hideDetail(ex, body, status);
        ExceptionTranslator.log(logger, ex, body, status, logStackTrace);
        if (request instanceof ServletWebRequest servletRequest) {
            recorder.record(servletRequest.getRequest(), status.value(), Problems.code(body, status), ex);
            HttpServletResponse response = servletRequest.getResponse();
            if (body instanceof ProblemDetail problem && status.isError() && response != null
                    && !response.isCommitted() && htmlErrors.isWantedBy(servletRequest.getRequest())) {
                sendToErrorPage(problem, headers, status, servletRequest.getRequest(), response);
                return null;
            }
        }
        return super.handleExceptionInternal(ex, body, headers, status, request);
    }

    private void sendToErrorPage(ProblemDetail problem, HttpHeaders headers, HttpStatusCode status,
            HttpServletRequest request, HttpServletResponse response) {
        problem.setStatus(status.value());
        RequestProblems.complete(problem, status, request);
        headers.forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
        try {
            htmlErrors.send(request, response, problem);
        }
        catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(
            @Nullable Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (body instanceof ProblemDetail problem && status.isError()) {
            RequestProblems.complete(problem, status,
                    request instanceof ServletWebRequest servletRequest ? servletRequest.getRequest() : null);
        }
        return super.createResponseEntity(body, headers, status, request);
    }
}
