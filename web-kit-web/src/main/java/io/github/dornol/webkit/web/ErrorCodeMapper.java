package io.github.dornol.webkit.web;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import org.jspecify.annotations.Nullable;
import org.springframework.web.ErrorResponse;

/**
 * Gives exceptions of other libraries an error code of the application. They are then answered like a
 * {@link BusinessException} with that code. Applications register implementations as beans.
 *
 * <p>It is asked for every exception that no {@code @ExceptionHandler} of the application handles, except for
 * {@link BusinessException} and those of Spring that are an {@link ErrorResponse}. With several beans, the first code
 * counts. If it throws, web-kit logs a warning and goes on without it.
 */
@FunctionalInterface
public interface ErrorCodeMapper {

    /**
     * Returns the code for an exception.
     *
     * @param exception the exception
     * @return the code, whose message is sent to the client, or {@code null} to leave the exception to web-kit
     */
    @Nullable ErrorCode map(Exception exception);
}
