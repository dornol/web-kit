package io.github.dornol.webkit.web.internal;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;

/**
 * Texts for the current locale. The messages of the application come first, then the texts built into web-kit
 * (English, Korean).
 */
public final class WebKitMessages {

    public static final String VALIDATION_FAILED = "web-kit.detail.validation-failed";
    public static final String CONFLICT = "web-kit.detail.conflict";
    public static final String UNKNOWN_PROPERTY = "web-kit.detail.unknown-property";
    public static final String SERVER_ERROR = "web-kit.detail.server-error";
    public static final String UNAUTHORIZED = "web-kit.detail.unauthorized";
    public static final String FORBIDDEN = "web-kit.detail.forbidden";
    public static final String TYPE_MISMATCH = "web-kit.message.type-mismatch";

    private static final String ERROR_PREFIX = "web-kit.error.";

    private final MessageSource application;
    private final MessageSource builtIn;

    public WebKitMessages(MessageSource application) {
        this.application = application;
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        // Not the default "messages", which belongs to the application.
        source.setBasename("io.github.dornol.webkit.web.internal.web-kit-messages");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        // Unsupported languages get English, whatever the locale of the server is.
        source.setFallbackToSystemLocale(false);
        this.builtIn = source;
    }

    /** Returns one of the fixed texts of web-kit. */
    public String get(String key) {
        String message = find(key);
        return message != null ? message : builtIn.getMessage(key, null, LocaleContextHolder.getLocale());
    }

    /** Returns the translation for the code, or the message of the exception, with the arguments filled in. */
    public String get(BusinessException ex) {
        ErrorCode errorCode = ex.errorCode();
        Object[] args = ex.args().isEmpty() ? null : ex.args().toArray();
        try {
            String message = find(ERROR_PREFIX + errorCode.code(), args);
            if (message != null) {
                return message;
            }
            return args == null ? errorCode.message()
                    : new MessageFormat(errorCode.message(), LocaleContextHolder.getLocale()).format(args);
        }
        catch (IllegalArgumentException broken) {
            // A broken pattern must not turn the error into another one.
            return errorCode.message();
        }
    }

    /** Returns the message of the application for the key, or the key itself, as Spring does for reasons. */
    public String getOrKey(String key) {
        String message = find(key);
        return message != null ? message : key;
    }

    private @Nullable String find(String key) {
        return find(key, null);
    }

    private @Nullable String find(String key, @Nullable Object @Nullable [] args) {
        // Spring does not expect null among the arguments, but MessageFormat prints it as "null".
        @SuppressWarnings("NullableProblems")
        String message = application.getMessage(key, args, null, LocaleContextHolder.getLocale());
        // With spring.messages.use-code-as-default-message=true a missing message comes back as its key.
        return key.equals(message) ? null : message;
    }
}
