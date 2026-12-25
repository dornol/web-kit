package io.github.dornol.webkit.web.guard;

import io.github.dornol.webkit.web.internal.IdempotencyGuard;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springframework.web.method.HandlerMethod;

/** Documents the header, without which the Swagger UI could not call the method. */
final class IdempotencyKeyCustomizer implements GlobalOperationCustomizer {

    @Override
    public Operation customize(Operation operation, HandlerMethod handlerMethod) {
        boolean documented = operation.getParameters() != null && operation.getParameters().stream()
                .anyMatch(parameter -> IdempotencyGuard.HEADER.equalsIgnoreCase(parameter.getName()));
        if (handlerMethod.hasMethodAnnotation(Idempotent.class) && !documented) {
            StringSchema schema = new StringSchema();
            schema.addType("string");
            operation.addParametersItem(new HeaderParameter().name(IdempotencyGuard.HEADER).required(true)
                    .description("Unique per operation, for example a UUID. Send the same one when repeating a request.")
                    .schema(schema));
        }
        return operation;
    }
}
