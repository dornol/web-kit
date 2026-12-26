package io.github.dornol.webkit.core;

import java.io.Serial;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Exception that carries an {@link ErrorCode}. Its message is {@link ErrorCode#message()}, with the arguments filled in.
 *
 * <pre>{@code
 * throw new BusinessException(StockError.OUT_OF_STOCK)
 *         .args(3)
 *         .data("available", 7);
 * }</pre>
 *
 * <p>Applications may throw it directly or extend it.
 */
public class BusinessException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** Serializable as long as the implementation is, which always holds for enums. */
    @SuppressWarnings("serial")
    private final ErrorCode errorCode;

    /** Serializable as long as the arguments are. */
    @SuppressWarnings("serial")
    private List<@Nullable Object> args = List.of();

    /** Serializable as long as the values are. */
    @SuppressWarnings("serial")
    private final Map<String, @Nullable Object> data = new LinkedHashMap<>();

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
    public final ErrorCode errorCode() {
        return errorCode;
    }

    /**
     * Sets the arguments for the placeholders of the message, replacing earlier ones.
     *
     * <p>Numbers are formatted for the locale, so {@code 1000} becomes {@code 1,000}. Pass identifiers as strings.
     *
     * @param args the values for <code>{0}</code>, <code>{1}</code> and so on
     * @return this exception
     */
    public final BusinessException args(@Nullable Object... args) {
        this.args = Collections.unmodifiableList(new ArrayList<>(Arrays.asList(args)));
        return this;
    }

    /**
     * Adds a value for the client. It is exposed as is, so it must not be sensitive.
     *
     * @param key the name of the value
     * @param value the value; {@code null} is left out of the response
     * @return this exception
     * @throws NullPointerException if {@code key} is {@code null}
     */
    public final BusinessException data(String key, @Nullable Object value) {
        data.put(Objects.requireNonNull(key, "key"), value);
        return this;
    }

    /**
     * Returns the arguments of the message.
     *
     * @return an unmodifiable list, empty if there are none
     */
    public final List<@Nullable Object> args() {
        return args;
    }

    /**
     * Returns the values for the client in the order they were added.
     *
     * @return an unmodifiable map, empty if there are none
     */
    public final Map<String, @Nullable Object> data() {
        return Collections.unmodifiableMap(data);
    }

    /**
     * Returns {@link ErrorCode#message()} with the arguments filled in.
     *
     * @return the message
     */
    @Override
    public String getMessage() {
        String message = errorCode.message();
        if (args.isEmpty()) {
            return message;
        }
        try {
            return new MessageFormat(message).format(args.toArray());
        }
        catch (IllegalArgumentException ex) {
            // A broken pattern must not hide the actual error.
            return message;
        }
    }
}
