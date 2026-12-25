package io.github.dornol.webkit.web.internal;

import java.time.Duration;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Tells the client to come back later. */
@SuppressWarnings("serial")
public final class RateLimitException extends ErrorResponseException {

    public static final HttpStatus STATUS = HttpStatus.TOO_MANY_REQUESTS;
    public static final String CODE = ProblemCodes.of(STATUS);

    public RateLimitException(Duration retryAfter) {
        super(STATUS);
        // Rounded up, because a request that comes too early is rejected again.
        long seconds = Math.max(1, (retryAfter.toMillis() + 999) / 1000);
        getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
    }

    /** Lets applications translate the text like that of their own error codes. */
    @Override
    public String getDetailMessageCode() {
        return "web-kit.error." + CODE;
    }

    /** It may have been thrown on a thread without the locale of the request, so the text is chosen here. */
    @Override
    public ProblemDetail updateAndGetBody(@Nullable MessageSource messageSource, Locale locale) {
        getBody().setDetail(IdempotencyException.text(CODE, locale));
        return super.updateAndGetBody(messageSource, locale);
    }
}
