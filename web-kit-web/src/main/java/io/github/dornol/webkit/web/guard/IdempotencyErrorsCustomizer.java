package io.github.dornol.webkit.web.guard;

import io.github.dornol.webkit.web.internal.IdempotencyException;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springframework.http.HttpStatus;
import org.springframework.web.method.HandlerMethod;

/**
 * Documents the errors of {@link Idempotent}. It runs after the customizer for the other errors of web-kit and adds
 * its examples to those responses. What the application has documented itself stays as it is.
 */
final class IdempotencyErrorsCustomizer implements GlobalOperationCustomizer {

    private static final String PROBLEM_JSON = org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON_VALUE;
    /** Added to the document by the {@code openapi} package, which this package does not depend on. */
    private static final String SCHEMA = "#/components/schemas/WebKitError";

    @Override
    public Operation customize(Operation operation, HandlerMethod handlerMethod) {
        if (handlerMethod.hasMethodAnnotation(Idempotent.class)) {
            IdempotencyException.documented().forEach(
                    (code, status) -> add(operation, status, code, IdempotencyException.englishText(code)));
        }
        return operation;
    }

    static void add(Operation operation, HttpStatus status, String code, String detail) {
        if (operation.getResponses() == null) {
            operation.setResponses(new ApiResponses());
        }
        ApiResponses responses = operation.getResponses();
        String key = Integer.toString(status.value());
        if (!responses.containsKey(key)) {
            if (responses.containsKey("4XX")) {
                return;
            }
            responses.addApiResponse(key, new ApiResponse().description(status.getReasonPhrase())
                    .content(new Content().addMediaType(PROBLEM_JSON,
                            new MediaType().schema(new Schema<>().$ref(SCHEMA)))));
        }
        MediaType content = contentOfWebKit(responses.get(key));
        if (content != null) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("title", status.getReasonPhrase());
            body.put("status", status.value());
            body.put("detail", detail);
            body.put("code", code);
            content.addExamples(code, new Example().summary(detail).value(body));
        }
    }

    private static @Nullable MediaType contentOfWebKit(ApiResponse response) {
        MediaType content = response.getContent() != null ? response.getContent().get(PROBLEM_JSON) : null;
        return content != null && content.getSchema() != null && SCHEMA.equals(content.getSchema().get$ref())
                ? content : null;
    }
}
