package io.github.dornol.webkit.web.internal;

import io.github.dornol.webkit.core.BusinessException;
import java.util.List;
import org.apache.commons.logging.Log;
import org.jspecify.annotations.Nullable;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.log.LogFormatUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.util.StringUtils;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.util.DisconnectedClientHelper;

/** Decides how exceptions are answered and logged. The texts are for the locale of {@code LocaleContextHolder}. */
public final class ExceptionTranslator {

    private final List<ExceptionMapper> mappers;
    private final WebKitMessages messages;

    public ExceptionTranslator(List<ExceptionMapper> mappers, WebKitMessages messages) {
        this.mappers = mappers;
        this.messages = messages;
    }

    /** Returns the response for any exception that is not an {@link ErrorResponse}, which has its own. */
    public ExceptionMapper.Mapping translate(Exception ex) {
        if (ex instanceof BusinessException businessException) {
            return new ExceptionMapper.Mapping(Problems.of(businessException, messages), false);
        }
        ResponseStatus annotation = AnnotatedElementUtils.findMergedAnnotation(ex.getClass(), ResponseStatus.class);
        if (annotation != null) {
            ProblemDetail body = ProblemDetail.forStatus(annotation.code());
            if (StringUtils.hasLength(annotation.reason())) {
                body.setDetail(messages.getOrKey(annotation.reason()));
            }
            return new ExceptionMapper.Mapping(body, false);
        }
        for (ExceptionMapper mapper : mappers) {
            ExceptionMapper.Mapping mapping = mapper.map(ex);
            if (mapping != null) {
                return mapping;
            }
        }
        HttpStatus status = RemoteCallErrors.status(ex);
        if (status == null) {
            // A call that @ConcurrencyLimit rejects means that the server is busy, not broken.
            status = ex instanceof InvocationRejectedException
                    ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        }
        return new ExceptionMapper.Mapping(ProblemDetail.forStatus(status), false);
    }

    /** Replaces texts that could tell clients about the inside of the server. */
    public void hideDetail(Throwable ex, @Nullable Object body, HttpStatusCode status) {
        if (status.is5xxServerError() && !(ex instanceof BusinessException) && body instanceof ProblemDetail problem) {
            problem.setDetail(messages.get(WebKitMessages.SERVER_ERROR));
        }
    }

    public static void log(Log logger, Throwable ex, @Nullable Object body, HttpStatusCode status,
            boolean logStackTrace) {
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
}
