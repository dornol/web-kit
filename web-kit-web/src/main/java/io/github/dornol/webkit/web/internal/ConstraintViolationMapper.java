package io.github.dornol.webkit.web.internal;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Maps {@link ConstraintViolationException}. Active only when Jakarta Validation is present. */
public final class ConstraintViolationMapper implements ExceptionMapper {

    private final WebKitMessages messages;

    public ConstraintViolationMapper(WebKitMessages messages) {
        this.messages = messages;
    }

    @Override
    public @Nullable Mapping map(Exception ex) {
        if (!(ex instanceof ConstraintViolationException violationException)) {
            return null;
        }
        Set<ConstraintViolation<?>> violations = violationException.getConstraintViolations();
        List<Map<String, String>> errors = violations == null ? List.of() : violations.stream()
                .map(violation -> Problems.error(field(violation.getPropertyPath()), violation.getMessage()))
                // The violations come as an unordered set.
                .sorted(Comparator.comparing(Map::toString))
                .toList();
        return new Mapping(
                Problems.validationFailed(messages.get(WebKitMessages.VALIDATION_FAILED), errors), false);
    }

    private static @Nullable String field(Path path) {
        boolean executable = false;
        for (Path.Node node : path) {
            ElementKind kind = node.getKind();
            if (kind == ElementKind.CROSS_PARAMETER || kind == ElementKind.RETURN_VALUE) {
                return null;
            }
            executable |= kind == ElementKind.METHOD || kind == ElementKind.CONSTRUCTOR;
        }
        String text = path.toString();
        return executable ? text.substring(text.indexOf('.') + 1) : text;
    }
}
