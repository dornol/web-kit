package io.github.dornol.webkit.mvc;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    private Problems() {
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
                problem.setInstance(URI.create(request.getRequestURI()));
            }
            catch (IllegalArgumentException ex) {
                // Not a valid URI. Answer without the instance.
            }
        }
        if (property(problem, CODE) == null) {
            problem.setProperty(CODE, ProblemCodes.of(status));
        }
        String traceId = MDC.get(TRACE_ID);
        if (StringUtils.hasLength(traceId)) {
            problem.setProperty(TRACE_ID, traceId);
        }
    }

    static @Nullable Object property(@Nullable Object body, String name) {
        return body instanceof ProblemDetail problem && problem.getProperties() != null
                ? problem.getProperties().get(name) : null;
    }
}
