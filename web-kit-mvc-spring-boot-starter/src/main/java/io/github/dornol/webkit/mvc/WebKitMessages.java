package io.github.dornol.webkit.mvc;

import io.github.dornol.webkit.core.ErrorCode;
import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;

/**
 * Texts for the current locale. The messages of the application come first, then the texts built into web-kit
 * (English, Korean).
 */
final class WebKitMessages {

    static final String VALIDATION_FAILED = "web-kit.detail.validation-failed";
    static final String CONFLICT = "web-kit.detail.conflict";
    static final String SERVER_ERROR = "web-kit.detail.server-error";
    static final String UNAUTHORIZED = "web-kit.detail.unauthorized";
    static final String FORBIDDEN = "web-kit.detail.forbidden";
    static final String TYPE_MISMATCH = "web-kit.message.type-mismatch";

    private static final String ERROR_PREFIX = "web-kit.error.";

    private final MessageSource application;
    private final MessageSource builtIn;

    WebKitMessages(MessageSource application) {
        this.application = application;
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        // Not the default "messages", which belongs to the application.
        source.setBasename("io.github.dornol.webkit.mvc.web-kit-messages");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        // Unsupported languages get English, whatever the locale of the server is.
        source.setFallbackToSystemLocale(false);
        this.builtIn = source;
    }

    /** Returns one of the fixed texts of web-kit. */
    String get(String key) {
        String message = find(key);
        return message != null ? message : builtIn.getMessage(key, null, LocaleContextHolder.getLocale());
    }

    /** Returns the translation for the code, or {@link ErrorCode#message()} if there is none. */
    String get(ErrorCode errorCode) {
        String message = find(ERROR_PREFIX + errorCode.code());
        return message != null ? message : errorCode.message();
    }

    /** Returns the message of the application for the key, or the key itself, as Spring does for reasons. */
    String getOrKey(String key) {
        String message = find(key);
        return message != null ? message : key;
    }

    private @Nullable String find(String key) {
        String message = application.getMessage(key, null, null, LocaleContextHolder.getLocale());
        // With spring.messages.use-code-as-default-message=true a missing message comes back as its key.
        return key.equals(message) ? null : message;
    }
}
