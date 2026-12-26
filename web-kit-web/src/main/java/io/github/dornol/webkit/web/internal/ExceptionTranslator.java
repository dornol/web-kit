package io.github.dornol.webkit.web.internal;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.web.ErrorCodeMapper;
import java.util.List;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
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

    private static final Log logger = LogFactory.getLog(ExceptionTranslator.class);

    private final ObjectProvider<ErrorCodeMapper> applicationMappers;
    private final List<ExceptionMapper> mappers;
    private final WebKitMessages messages;

    /** The mappers of the application are looked up when needed, so that they may depend on anything. */
    public ExceptionTranslator(ObjectProvider<ErrorCodeMapper> applicationMappers, List<ExceptionMapper> mappers,
            WebKitMessages messages) {
        this.applicationMappers = applicationMappers;
        this.mappers = mappers;
        this.messages = messages;
    }

    /** Returns the response for any exception that is not an {@link ErrorResponse}, which has its own. */
    public ExceptionMapper.Mapping translate(Exception ex) {
        ProblemDetail problem = applicationProblem(ex);
        if (problem != null) {
            return new ExceptionMapper.Mapping(problem, false);
        }
        ExceptionMapper.Mapping mapping = translateUnknown(ex);
        hideDetail(mapping.body(), HttpStatusCode.valueOf(mapping.body().getStatus()));
        return mapping;
    }

    /** Returns the response if the application has an error code for the exception, otherwise {@code null}. */
    public @Nullable ProblemDetail applicationProblem(@Nullable Throwable thrown) {
        if (thrown instanceof BusinessException business) {
            return Problems.of(business, messages);
        }
        ErrorCode code = thrown instanceof Exception ex && !(ex instanceof ErrorResponse) ? errorCode(ex) : null;
        return code != null ? Problems.of(new BusinessException(code), messages) : null;
    }

    private @Nullable ErrorCode errorCode(Exception ex) {
        for (ErrorCodeMapper mapper : applicationMappers.orderedStream().toList()) {
            try {
                ErrorCode code = mapper.map(ex);
                if (code != null) {
                    return code;
                }
            }
            catch (RuntimeException failure) {
                logger.warn("ErrorCodeMapper " + mapper.getClass().getName() + " failed", failure);
            }
        }
        return null;
    }

    private ExceptionMapper.Mapping translateUnknown(Exception ex) {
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

    /** Replaces texts that could tell clients about the inside of the server. Not for errors of the application. */
    public void hideDetail(@Nullable Object body, HttpStatusCode status) {
        if (status.is5xxServerError() && body instanceof ProblemDetail problem) {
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
