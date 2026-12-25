package io.github.dornol.webkit.mvc;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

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

    static @Nullable Object property(@Nullable Object body, String name) {
        return body instanceof ProblemDetail problem && problem.getProperties() != null
                ? problem.getProperties().get(name) : null;
    }
}
