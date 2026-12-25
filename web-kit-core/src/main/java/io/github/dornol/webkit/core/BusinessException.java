package io.github.dornol.webkit.core;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Exception that carries an {@link ErrorCode}. Its message is {@link ErrorCode#message()}.
 *
 * <p>Applications may throw it directly or extend it.
 */
public class BusinessException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Serializable as long as the implementation is, which always holds for enums. */
    @SuppressWarnings("serial")
    private final ErrorCode errorCode;

    /**
     * Creates an exception for the given error.
     *
     * @param errorCode the error to report
     * @throws NullPointerException if {@code errorCode} is {@code null}
     */
    public BusinessException(ErrorCode errorCode) {
        super(Objects.requireNonNull(errorCode, "errorCode").message());
        this.errorCode = errorCode;
    }

    /**
     * Creates an exception for the given error with the exception that caused it.
     *
     * @param errorCode the error to report
     * @param cause the cause, may be {@code null}
     * @throws NullPointerException if {@code errorCode} is {@code null}
     */
    public BusinessException(ErrorCode errorCode, @Nullable Throwable cause) {
        super(Objects.requireNonNull(errorCode, "errorCode").message(), cause);
        this.errorCode = errorCode;
    }

    /**
     * Returns the error this exception reports.
     *
     * @return the error, never {@code null}
     */
    public ErrorCode errorCode() {
        return errorCode;
    }
}
