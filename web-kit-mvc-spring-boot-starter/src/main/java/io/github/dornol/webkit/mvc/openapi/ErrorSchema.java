package io.github.dornol.webkit.mvc.openapi;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** The schema of the error body. */
final class ErrorSchema {

    /** Not {@code ProblemDetail}, which springdoc uses when a controller returns that class. */
    static final String NAME = "WebKitError";

    private ErrorSchema() {
    }

    static void addTo(OpenAPI openApi) {
        if (openApi.getComponents() == null) {
            openApi.setComponents(new Components());
        }
        openApi.getComponents().addSchemas(NAME, create());
    }

    private static Schema<?> create() {
        Schema<?> error = schema("object", "One rejected value")
                .addProperty("field", schema("string", "Missing if the error is not about a single field"))
                .addProperty("message", schema("string", null));
        error.setRequired(List.of("message"));
        Schema<?> errors = schema("array", "Only with the code VALIDATION_FAILED");
        errors.setItems(error);

        Schema<?> problem = schema("object", "Error response (RFC 9457). Some codes add further fields.")
                .addProperty("type", schema("string", "Missing unless the application sets it"))
                .addProperty("title", schema("string", null))
                .addProperty("status", schema("integer", null))
                .addProperty("detail", schema("string", "Text for users"))
                .addProperty("instance", schema("string", "Path of the request"))
                .addProperty("code", schema("string", "Identifies the error. Use it for decisions in clients."))
                .addProperty("traceId", schema("string", "Only with tracing"))
                .addProperty("errors", errors);
        problem.setRequired(List.of("status", "code"));
        return problem;
    }

    /** OpenAPI 3.0 documents are written from {@code type}, 3.1 documents from {@code types}. */
    private static Schema<?> schema(String type, @Nullable String description) {
        Schema<?> schema = new Schema<>();
        schema.setType(type);
        schema.addType(type);
        schema.setDescription(description);
        return schema;
    }
}
