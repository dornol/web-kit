package io.github.dornol.webkit.mvc;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.util.StringUtils;

/** Names and factories for the response body. */
final class Problems {

    static final String CODE = "code";
    static final String TRACE_ID = "traceId";
    static final String ERRORS = "errors";

    /** Fields that the data of an exception cannot replace. */
    private static final Set<String> RESERVED =
            Set.of("type", "title", "status", "detail", "instance", CODE, TRACE_ID, ERRORS);

    private static final Log logger = LogFactory.getLog(Problems.class);

    private Problems() {
    }

    static ProblemDetail of(BusinessException ex, WebKitMessages messages) {
        ErrorCode errorCode = ex.errorCode();
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status(errorCode.type()), messages.get(ex));
        body.setProperty(CODE, errorCode.code());
        ex.data().forEach((key, value) -> {
            if (RESERVED.contains(key)) {
                logger.warn("Ignoring data \"" + key + "\" of " + errorCode.code()
                        + ", because the response has a field of that name");
            }
            else if (value != null) {
                body.setProperty(key, value);
            }
        });
        return body;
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
            case EXTERNAL_TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
            case INTERNAL -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }

    /** Returns the text for errors of which only the status is known, or {@code null} if there is none. */
    static @Nullable String fixedDetail(HttpStatusCode status, WebKitMessages messages) {
        return switch (status.value()) {
            case 400 -> messages.get(WebKitMessages.VALIDATION_FAILED);
            case 401 -> messages.get(WebKitMessages.UNAUTHORIZED);
            case 403 -> messages.get(WebKitMessages.FORBIDDEN);
            default -> status.is5xxServerError() ? messages.get(WebKitMessages.SERVER_ERROR) : null;
        };
    }

    static ProblemDetail validationFailed(String detail, List<Map<String, String>> errors) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        body.setProperty(CODE, ProblemCodes.VALIDATION_FAILED);
        body.setProperty(ERRORS, errors);
        return body;
    }

    /** Creates one entry of {@code errors}. The field is left out when the error is not about a single field. */
    static Map<String, String> error(@Nullable String field, String message) {
        Map<String, String> error = new LinkedHashMap<>();
        if (field != null && !field.isEmpty()) {
            error.put("field", field);
        }
        error.put("message", message);
        return error;
    }

    /** Fills in the instance, the code and the trace id, unless they are already there. */
    static void complete(ProblemDetail problem, HttpStatusCode status, @Nullable HttpServletRequest request) {
        // Spring MVC fills in the instance only up to 7.0, so set it here for the same format on every version.
        if (problem.getInstance() == null && request != null) {
            try {
                problem.setInstance(URI.create(requestUri(request)));
            }
            catch (IllegalArgumentException ex) {
                // Not a valid URI. Answer without the instance.
            }
        }
        if (property(problem, CODE) == null) {
            problem.setProperty(CODE, ProblemCodes.of(status));
        }
        String traceId = traceId(request);
        if (StringUtils.hasLength(traceId)) {
            problem.setProperty(TRACE_ID, traceId);
        }
    }

    /** In an error dispatch the request is for {@code /error}, and the failed one is in an attribute. */
    static String requestUri(HttpServletRequest request) {
        return request.getDispatcherType() == DispatcherType.ERROR
                && request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) instanceof String uri
                ? uri : request.getRequestURI();
    }

    /**
     * Prefers the id that {@link TraceIdFilter} sent as header. In an error dispatch the MDC is empty, or has the id
     * of an unrelated trace started by the observations of Spring Security.
     */
    static @Nullable String traceId(@Nullable HttpServletRequest request) {
        if (request != null && request.getAttribute(TraceIdFilter.TRACE_ID_ATTRIBUTE) instanceof String traceId) {
            return traceId;
        }
        return MDC.get(TRACE_ID);
    }

    /** Returns the code of the body, or the default code of the status. */
    static String code(@Nullable Object body, HttpStatusCode status) {
        Object code = property(body, CODE);
        return code != null ? code.toString() : ProblemCodes.of(status);
    }

    static @Nullable Object property(@Nullable Object body, String name) {
        return body instanceof ProblemDetail problem && problem.getProperties() != null
                ? problem.getProperties().get(name) : null;
    }
}
