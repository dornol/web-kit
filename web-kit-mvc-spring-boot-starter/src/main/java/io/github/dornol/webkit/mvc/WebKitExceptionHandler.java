package io.github.dornol.webkit.mvc;

import io.github.dornol.webkit.core.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.core.log.LogFormatUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.util.StringUtils;
import org.springframework.validation.Errors;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.util.DisconnectedClientHelper;

/** Answers every exception that reaches Spring MVC with a {@link ProblemDetail} that has a {@code code}, or with an error page. */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
class WebKitExceptionHandler extends ResponseEntityExceptionHandler {

    private final List<ExceptionMapper> mappers;
    private final @Nullable SecurityFilterExceptions securityFilterExceptions;
    private final WebKitMessages messages;
    private final ErrorRecorder recorder;
    private final HtmlErrors htmlErrors;

    WebKitExceptionHandler(List<ExceptionMapper> mappers,
            @Nullable SecurityFilterExceptions securityFilterExceptions, WebKitMessages messages,
            ErrorRecorder recorder, HtmlErrors htmlErrors) {
        this.mappers = mappers;
        this.securityFilterExceptions = securityFilterExceptions;
        this.messages = messages;
        this.recorder = recorder;
        this.htmlErrors = htmlErrors;
    }

    @ExceptionHandler(BusinessException.class)
    @Nullable ResponseEntity<Object> handleBusinessException(BusinessException ex, WebRequest request) {
        ProblemDetail body = Problems.of(ex, messages);
        HttpStatusCode status = HttpStatusCode.valueOf(body.getStatus());
        return handleExceptionInternal(ex, body, new HttpHeaders(), status, request);
    }

    @ExceptionHandler(Exception.class)
    @Nullable ResponseEntity<Object> handleAnyException(Exception ex, WebRequest request) throws Exception {
        if (securityFilterExceptions != null && securityFilterExceptions.contains(ex)) {
            throw ex;
        }
        if (ex instanceof ErrorResponse response) {
            return handleExceptionInternal(ex, null, response.getHeaders(), response.getStatusCode(), request);
        }
        ResponseStatus annotation = AnnotatedElementUtils.findMergedAnnotation(ex.getClass(), ResponseStatus.class);
        if (annotation != null) {
            ProblemDetail body = ProblemDetail.forStatus(annotation.code());
            if (StringUtils.hasLength(annotation.reason())) {
                body.setDetail(messages.getOrKey(annotation.reason()));
            }
            return handleExceptionInternal(ex, body, new HttpHeaders(), annotation.code(), request);
        }
        for (ExceptionMapper mapper : mappers) {
            ExceptionMapper.Mapping mapping = mapper.map(ex);
            if (mapping != null) {
                HttpStatusCode status = HttpStatusCode.valueOf(mapping.body().getStatus());
                return respond(ex, mapping.body(), new HttpHeaders(), status, request, mapping.logStackTrace());
            }
        }
        HttpStatus status = RemoteCallErrors.status(ex);
        if (status == null) {
            // A call that @ConcurrencyLimit rejects means that the server is busy, not broken.
            status = ex instanceof InvocationRejectedException
                    ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        }
        return handleExceptionInternal(ex, ProblemDetail.forStatus(status), new HttpHeaders(), status, request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = new ArrayList<>();
        addErrors(errors, "", ex.getBindingResult());
        return handleExceptionInternal(ex, validationFailed(errors), headers, status, request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (ex.isForReturnValue()) {
            // A wrong return value is a server bug; Spring reports it as 500.
            return handleExceptionInternal(ex, null, headers, status, request);
        }
        List<Map<String, String>> errors = new ArrayList<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            String index = result.getContainerIndex() != null ? "[" + result.getContainerIndex() + "]" : "";
            if (result instanceof ParameterErrors beanErrors) {
                addErrors(errors, index.isEmpty() ? "" : index + ".", beanErrors);
                continue;
            }
            String name = result.getMethodParameter().getParameterName();
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                errors.add(Problems.error(name != null ? name + index : null, message(error)));
            }
        }
        for (MessageSourceResolvable error : ex.getCrossParameterValidationResults()) {
            errors.add(Problems.error(null, message(error)));
        }
        return handleExceptionInternal(ex, validationFailed(errors), headers, status, request);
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
        if (status.is5xxServerError() && !(ex instanceof BusinessException) && body instanceof ProblemDetail problem) {
            problem.setDetail(messages.get(WebKitMessages.SERVER_ERROR));
        }
        log(ex, body, status, logStackTrace);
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
        Problems.complete(problem, status, request);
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
            HttpServletRequest servletRequest = request instanceof ServletWebRequest servletWebRequest
                    ? servletWebRequest.getRequest() : null;
            Problems.complete(problem, status, servletRequest);
        }
        return super.createResponseEntity(body, headers, status, request);
    }

    private void log(Exception ex, @Nullable Object body, HttpStatusCode status, boolean logStackTrace) {
        Object errors = Problems.property(body, Problems.ERRORS);
        // Validation exceptions print rejected values, which may be secrets. Log only fields and messages.
        String cause = errors != null ? ex.getClass().getName() + ": " + errors : ex.toString();
        String message = status.value() + " " + Problems.code(body, status) + " "
                + LogFormatUtils.formatValue(cause, -1, true);
        if (status.is5xxServerError() && !DisconnectedClientHelper.isClientDisconnectedException(ex)) {
            logger.error(message, ex);
        }
        else if (logStackTrace) {
            logger.warn(message, ex);
        }
        else {
            logger.warn(message);
        }
    }

    private ProblemDetail validationFailed(List<Map<String, String>> errors) {
        return Problems.validationFailed(messages.get(WebKitMessages.VALIDATION_FAILED), errors);
    }

    private void addErrors(List<Map<String, String>> target, String prefix, Errors source) {
        for (ObjectError error : source.getAllErrors()) {
            String field = error instanceof FieldError fieldError ? prefix + fieldError.getField() : null;
            target.add(Problems.error(field, message(error)));
        }
    }

    private String message(MessageSourceResolvable error) {
        MessageSourceResolvable resolvable = error;
        if (error instanceof FieldError fieldError && fieldError.isBindingFailure()) {
            // The default message contains class names and the rejected value.
            resolvable = new DefaultMessageSourceResolvable(
                    error.getCodes(), error.getArguments(), messages.get(WebKitMessages.TYPE_MISMATCH)) {
                @Override
                public boolean shouldRenderDefaultMessage() {
                    return false;
                }
            };
        }
        MessageSource messageSource = getMessageSource();
        String message = messageSource != null && resolvable.getDefaultMessage() != null
                ? messageSource.getMessage(resolvable, LocaleContextHolder.getLocale())
                : resolvable.getDefaultMessage();
        return message != null ? message : messages.get(WebKitMessages.VALIDATION_FAILED);
    }
}
