package io.github.dornol.webkit.web.openapi;

import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import jakarta.validation.Constraint;
import jakarta.validation.Valid;
import java.lang.annotation.Annotation;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpStatus;
import org.springframework.validation.Errors;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.method.HandlerMethod;

/** Adds the error responses of web-kit to an operation. What the application has documented itself stays as it is. */
final class ErrorResponsesCustomizer implements GlobalOperationCustomizer {

    private static final String PROBLEM_JSON = org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    @Override
    public Operation customize(Operation operation, HandlerMethod handlerMethod) {
        ApiResponses responses = operation.getResponses();
        if (responses == null) {
            responses = new ApiResponses();
            operation.setResponses(responses);
        }

        Map<HttpStatus, Map<String, Example>> examples = new TreeMap<>();
        for (ApiErrors errors : AnnotatedElementUtils.findMergedRepeatableAnnotations(
                handlerMethod.getMethod(), ApiErrors.class, ApiErrors.List.class)) {
            for (ErrorCode code : codes(errors, handlerMethod)) {
                add(examples, status(code.type()), code.code(), code.message(), Map.of());
            }
        }
        if (isValidated(handlerMethod) && isOpen(HttpStatus.BAD_REQUEST, "4XX", responses, examples)) {
            add(examples, HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "The request is not valid",
                    Map.of("errors", List.of(Map.of("field", "name", "message", "must not be blank"))));
        }
        if (isOpen(HttpStatus.INTERNAL_SERVER_ERROR, "5XX", responses, examples)) {
            add(examples, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An error occurred on the server",
                    Map.of());
        }

        for (Map.Entry<HttpStatus, Map<String, Example>> entry : examples.entrySet()) {
            addResponse(responses, entry.getKey(), entry.getValue());
        }
        return operation;
    }

    private static List<ErrorCode> codes(ApiErrors errors, HandlerMethod handlerMethod) {
        ErrorCode[] all = errors.type().getEnumConstants();
        if (all == null) {
            throw new IllegalStateException("@ApiErrors on " + handlerMethod + " needs an enum, but "
                    + errors.type().getName() + " is not one");
        }
        if (errors.codes().length == 0) {
            return List.of(all);
        }
        return Arrays.stream(errors.codes())
                .map(name -> Arrays.stream(all).filter(code -> code.code().equals(name)).findFirst()
                        .orElseThrow(() -> new IllegalStateException("@ApiErrors on " + handlerMethod
                                + " has the code " + name + ", which " + errors.type().getName() + " does not have")))
                .toList();
    }

    /** Whether an automatic example may be added without touching a response of the application. */
    private static boolean isOpen(HttpStatus status, String range, ApiResponses responses,
            Map<HttpStatus, Map<String, Example>> examples) {
        return examples.containsKey(status)
                || !responses.containsKey(Integer.toString(status.value())) && !responses.containsKey(range);
    }

    private static void add(Map<HttpStatus, Map<String, Example>> examples, HttpStatus status, String code,
            String detail, Map<String, Object> more) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", status.getReasonPhrase());
        body.put("status", status.value());
        body.put("detail", detail);
        body.put("code", code);
        body.putAll(more);
        examples.computeIfAbsent(status, key -> new LinkedHashMap<>())
                .put(code, new Example().summary(detail).value(body));
    }

    private static void addResponse(ApiResponses responses, HttpStatus status, Map<String, Example> examples) {
        ApiResponse response = responses.computeIfAbsent(Integer.toString(status.value()),
                key -> new ApiResponse().description(status.getReasonPhrase()));
        if (response.getContent() == null) {
            response.setContent(new Content());
        }
        response.getContent().computeIfAbsent(PROBLEM_JSON, key -> {
            MediaType content = new MediaType().schema(new Schema<>().$ref(ErrorSchema.NAME));
            content.setExamples(examples);
            return content;
        });
    }

    private static boolean isValidated(HandlerMethod handlerMethod) {
        MethodParameter[] parameters = handlerMethod.getMethodParameters();
        for (int i = 0; i < parameters.length; i++) {
            // With an Errors parameter behind it, the controller handles the errors itself.
            boolean handled = i + 1 < parameters.length
                    && Errors.class.isAssignableFrom(parameters[i + 1].getParameterType());
            if (!handled && Stream.of(parameters[i].getParameterAnnotations())
                    .anyMatch(ErrorResponsesCustomizer::isValidation)) {
                return true;
            }
        }
        return handlerMethod.shouldValidateArguments();
    }

    private static boolean isValidation(Annotation annotation) {
        Class<? extends Annotation> type = annotation.annotationType();
        return type == Valid.class || type == Validated.class || type.isAnnotationPresent(Constraint.class);
    }

    /** The same mapping as in the exception handler, which this package does not depend on. A test compares them. */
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
}
