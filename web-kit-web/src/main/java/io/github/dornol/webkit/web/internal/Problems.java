package io.github.dornol.webkit.web.internal;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.util.StringUtils;

/** Names and factories for the response body. */
public final class Problems {

    public static final String CODE = "code";
    public static final String TRACE_ID = "traceId";
    public static final String ERRORS = "errors";

    /** Fields that the data of an exception cannot replace. */
    private static final Set<String> RESERVED =
            Set.of("type", "title", "status", "detail", "instance", CODE, TRACE_ID, ERRORS);

    private static final Log logger = LogFactory.getLog(Problems.class);

    private Problems() {
    }

    public static ProblemDetail of(BusinessException ex, WebKitMessages messages) {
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
    public static @Nullable String fixedDetail(HttpStatusCode status, WebKitMessages messages) {
        return switch (status.value()) {
            case 400 -> messages.get(WebKitMessages.VALIDATION_FAILED);
            case 401 -> messages.get(WebKitMessages.UNAUTHORIZED);
            case 403 -> messages.get(WebKitMessages.FORBIDDEN);
            default -> status.is5xxServerError() ? messages.get(WebKitMessages.SERVER_ERROR) : null;
        };
    }

    public static ProblemDetail validationFailed(String detail, List<Map<String, String>> errors) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        body.setProperty(CODE, ProblemCodes.VALIDATION_FAILED);
        body.setProperty(ERRORS, errors);
        return body;
    }

    /** Creates one entry of {@code errors}. The field is left out when the error is not about a single field. */
    public static Map<String, String> error(@Nullable String field, String message) {
        Map<String, String> error = new LinkedHashMap<>();
        if (field != null && !field.isEmpty()) {
            error.put("field", field);
        }
        error.put("message", message);
        return error;
    }

    /** Fills in the instance, the code and the trace id, unless they are already there. */
    public static void complete(ProblemDetail problem, HttpStatusCode status, @Nullable String path,
            @Nullable String traceId) {
        // Spring fills in the instance only up to 7.0, so set it here for the same format on every version.
        if (problem.getInstance() == null && path != null) {
            try {
                problem.setInstance(URI.create(path));
            }
            catch (IllegalArgumentException ex) {
                // Not a valid URI. Answer without the instance.
            }
        }
        if (property(problem, CODE) == null) {
            problem.setProperty(CODE, ProblemCodes.of(status));
        }
        if (StringUtils.hasLength(traceId)) {
            problem.setProperty(TRACE_ID, traceId);
        }
    }

    /** Returns the fields as a map, in the order of the JSON that Spring writes. */
    public static Map<String, @Nullable Object> toMap(ProblemDetail problem) {
        Map<String, @Nullable Object> body = new LinkedHashMap<>();
        if (problem.getType() != null) {
            body.put("type", problem.getType().toString());
        }
        body.put("title", problem.getTitle());
        body.put("status", problem.getStatus());
        if (problem.getDetail() != null) {
            body.put("detail", problem.getDetail());
        }
        if (problem.getInstance() != null) {
            body.put("instance", problem.getInstance().toString());
        }
        if (problem.getProperties() != null) {
            body.putAll(problem.getProperties());
        }
        return body;
    }

    /** Returns the code of the body, or the default code of the status. */
    public static String code(@Nullable Object body, HttpStatusCode status) {
        Object code = property(body, CODE);
        return code != null ? code.toString() : ProblemCodes.of(status);
    }

    public static @Nullable Object property(@Nullable Object body, String name) {
        return body instanceof ProblemDetail problem && problem.getProperties() != null
                ? problem.getProperties().get(name) : null;
    }
}
