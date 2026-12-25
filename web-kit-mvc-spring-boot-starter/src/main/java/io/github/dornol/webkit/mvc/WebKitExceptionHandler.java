package io.github.dornol.webkit.mvc;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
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

/** Answers every exception that reaches Spring MVC with a {@link ProblemDetail} that has a {@code code}. */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
class WebKitExceptionHandler extends ResponseEntityExceptionHandler {

    private final List<ExceptionMapper> mappers;
    private final @Nullable SecurityFilterExceptions securityFilterExceptions;
    private final WebKitMessages messages;

    WebKitExceptionHandler(List<ExceptionMapper> mappers,
            @Nullable SecurityFilterExceptions securityFilterExceptions, WebKitMessages messages) {
        this.mappers = mappers;
        this.securityFilterExceptions = securityFilterExceptions;
        this.messages = messages;
    }

    @ExceptionHandler(BusinessException.class)
    @Nullable ResponseEntity<Object> handleBusinessException(BusinessException ex, WebRequest request) {
        ErrorCode errorCode = ex.errorCode();
        HttpStatus status = status(errorCode.type());
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, messages.get(errorCode));
        body.setProperty(Problems.CODE, errorCode.code());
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
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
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
        return super.handleExceptionInternal(ex, body, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(
            @Nullable Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (body instanceof ProblemDetail problem && status.isError()) {
            if (problem.getInstance() == null) {
                problem.setInstance(requestPath(request));
            }
            if (Problems.property(problem, Problems.CODE) == null) {
                problem.setProperty(Problems.CODE, ProblemCodes.of(status));
            }
            String traceId = MDC.get(Problems.TRACE_ID);
            if (StringUtils.hasLength(traceId)) {
                problem.setProperty(Problems.TRACE_ID, traceId);
            }
        }
        return super.createResponseEntity(body, headers, status, request);
    }

    /** Spring MVC fills in the instance only up to 7.0, so set it here for the same format on every version. */
    private static @Nullable URI requestPath(WebRequest request) {
        if (!(request instanceof ServletWebRequest servletRequest)) {
            return null;
        }
        try {
            return URI.create(servletRequest.getRequest().getRequestURI());
        }
        catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private void log(Exception ex, @Nullable Object body, HttpStatusCode status, boolean logStackTrace) {
        Object code = Problems.property(body, Problems.CODE);
        Object errors = Problems.property(body, Problems.ERRORS);
        // Validation exceptions print rejected values, which may be secrets. Log only fields and messages.
        String cause = errors != null ? ex.getClass().getName() + ": " + errors : ex.toString();
        String message = status.value() + " " + (code != null ? code : ProblemCodes.of(status)) + " "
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

    private static HttpStatus status(ErrorType type) {
        return switch (type) {
            case INVALID -> HttpStatus.BAD_REQUEST;
            case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            case PERMISSION_DENIED -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case LIMIT_EXCEEDED -> HttpStatus.TOO_MANY_REQUESTS;
            case EXTERNAL -> HttpStatus.BAD_GATEWAY;
            case INTERNAL -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }
}
