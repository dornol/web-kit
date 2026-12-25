package io.github.dornol.webkit.mvc.guard;

import org.jspecify.annotations.Nullable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Rejects a request before it reaches the controller. */
@SuppressWarnings("serial")
final class IdempotencyException extends ErrorResponseException {

    private static final ResourceBundleMessageSource MESSAGES = messages();

    private final @Nullable String code;

    private IdempotencyException(HttpStatus status, @Nullable String code, @Nullable Throwable cause) {
        super(status, body(status, code), cause);
        this.code = code;
    }

    static IdempotencyException keyRequired() {
        return new IdempotencyException(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_REQUIRED", null);
    }

    static IdempotencyException inProgress() {
        return new IdempotencyException(HttpStatus.CONFLICT, "IDEMPOTENCY_IN_PROGRESS", null);
    }

    static IdempotencyException keyReused() {
        return new IdempotencyException(HttpStatus.UNPROCESSABLE_CONTENT, "IDEMPOTENCY_KEY_REUSED", null);
    }

    static IdempotencyException storeFailed(RuntimeException cause) {
        return new IdempotencyException(HttpStatus.SERVICE_UNAVAILABLE, null, cause);
    }

    /** Lets applications translate the text like that of their own error codes. */
    @Override
    public String getDetailMessageCode() {
        return code != null ? "web-kit.error." + code : super.getDetailMessageCode();
    }

    private static ProblemDetail body(HttpStatus status, @Nullable String code) {
        ProblemDetail body = ProblemDetail.forStatus(status);
        if (code != null) {
            body.setDetail(MESSAGES.getMessage(code, null, LocaleContextHolder.getLocale()));
            body.setProperty("code", code);
        }
        return body;
    }

    private static ResourceBundleMessageSource messages() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("io.github.dornol.webkit.mvc.guard.web-kit-guard-messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        source.setBundleClassLoader(IdempotencyException.class.getClassLoader());
        return source;
    }
}
