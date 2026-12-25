package io.github.dornol.webkit.web.internal;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Rejects a request before it reaches the controller. */
@SuppressWarnings("serial")
public final class IdempotencyException extends ErrorResponseException {

    private static final ResourceBundleMessageSource MESSAGES = messages();

    private final @Nullable String code;

    private IdempotencyException(HttpStatus status, @Nullable String code, @Nullable Throwable cause) {
        super(status, body(status, code), cause);
        this.code = code;
    }

    public static IdempotencyException keyRequired() {
        return new IdempotencyException(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_REQUIRED", null);
    }

    public static IdempotencyException inProgress() {
        return new IdempotencyException(HttpStatus.CONFLICT, "IDEMPOTENCY_IN_PROGRESS", null);
    }

    public static IdempotencyException keyReused() {
        return new IdempotencyException(HttpStatus.UNPROCESSABLE_CONTENT, "IDEMPOTENCY_KEY_REUSED", null);
    }

    public static IdempotencyException storeFailed(RuntimeException cause) {
        return new IdempotencyException(HttpStatus.SERVICE_UNAVAILABLE, null, cause);
    }

    /** The codes for the API document. A failed store has no code of its own. */
    public static Map<String, HttpStatus> documented() {
        Map<String, HttpStatus> codes = new LinkedHashMap<>();
        for (IdempotencyException exception : List.of(keyRequired(), inProgress(), keyReused())) {
            if (exception.code != null) {
                codes.put(exception.code, HttpStatus.valueOf(exception.getStatusCode().value()));
            }
        }
        return codes;
    }

    /** springdoc caches the document, so its texts must not depend on who asks first. */
    public static String englishText(String code) {
        return text(code, Locale.ENGLISH);
    }

    static String text(String code, Locale locale) {
        return MESSAGES.getMessage(code, null, locale);
    }

    /** Lets applications translate the text like that of their own error codes. */
    @Override
    public String getDetailMessageCode() {
        return code != null ? "web-kit.error." + code : super.getDetailMessageCode();
    }

    private static ProblemDetail body(HttpStatus status, @Nullable String code) {
        ProblemDetail body = ProblemDetail.forStatus(status);
        if (code != null) {
            body.setDetail(text(code, LocaleContextHolder.getLocale()));
            body.setProperty("code", code);
        }
        return body;
    }

    private static ResourceBundleMessageSource messages() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("io.github.dornol.webkit.web.internal.web-kit-guard-messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        source.setBundleClassLoader(IdempotencyException.class.getClassLoader());
        return source;
    }
}
