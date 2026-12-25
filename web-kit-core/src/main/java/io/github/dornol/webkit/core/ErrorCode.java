package io.github.dornol.webkit.core;

/**
 * An error an application can report. Usually implemented by an enum.
 *
 * <pre>{@code
 * public enum OrderError implements ErrorCode {
 *     ORDER_NOT_FOUND(ErrorType.NOT_FOUND, "Order not found");
 *
 *     private final ErrorType type;
 *     private final String message;
 *
 *     OrderError(ErrorType type, String message) {
 *         this.type = type;
 *         this.message = message;
 *     }
 *
 *     public ErrorType type() { return type; }
 *     public String code() { return name(); }
 *     public String message() { return message; }
 * }
 * }</pre>
 */
public interface ErrorCode {

    /**
     * Returns the category of this error.
     *
     * @return the category, never {@code null}
     */
    ErrorType type();

    /**
     * Returns the stable identifier that clients branch on, such as {@code "ORDER_NOT_FOUND"}.
     *
     * @return the identifier, never {@code null}
     */
    String code();

    /**
     * Returns the default message for this error. It is exposed to clients, whatever the {@link #type()},
     * so it must not contain internal details. A web module may replace it with a translation found by
     * {@link #code()}.
     *
     * <p>It may contain {@link java.text.MessageFormat} placeholders such as <code>{0}</code>, which are filled in
     * from {@link BusinessException#args(Object...)}. Without arguments the message is used literally.
     *
     * @return the message, never {@code null}
     */
    String message();
}
