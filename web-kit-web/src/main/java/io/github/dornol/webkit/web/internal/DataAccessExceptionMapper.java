package io.github.dornol.webkit.web.internal;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/** Maps data conflicts to 409. Active only when spring-tx is present. */
public final class DataAccessExceptionMapper implements ExceptionMapper {

    private final WebKitMessages messages;

    public DataAccessExceptionMapper(WebKitMessages messages) {
        this.messages = messages;
    }

    @Override
    public @Nullable Mapping map(Exception ex) {
        if (ex instanceof OptimisticLockingFailureException) {
            return new Mapping(conflict(), false);
        }
        if (ex instanceof DataIntegrityViolationException) {
            // Also raised for server bugs such as NOT NULL violations, so keep the stack trace.
            return new Mapping(conflict(), true);
        }
        return null;
    }

    private ProblemDetail conflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, messages.get(WebKitMessages.CONFLICT));
    }
}
