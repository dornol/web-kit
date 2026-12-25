package io.github.dornol.webkit.web.internal;

import org.jspecify.annotations.Nullable;
import org.springframework.http.ProblemDetail;

/**
 * Maps exceptions of an optional dependency. The catch-all handler asks these mappers, so that it never refers to
 * classes that may be missing, and no extra advice competes with the advices of the application.
 */
public interface ExceptionMapper {

    /** Returns the mapping, or {@code null} if this mapper does not know the exception. */
    @Nullable Mapping map(Exception ex);

    /**
     * Result of a mapping.
     *
     * @param body the response body, whose status is also the response status
     * @param logStackTrace whether to log the stack trace even though the status is 4xx
     */
    record Mapping(ProblemDetail body, boolean logStackTrace) {
    }
}
