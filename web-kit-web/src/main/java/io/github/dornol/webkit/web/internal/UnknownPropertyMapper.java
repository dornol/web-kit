package io.github.dornol.webkit.web.internal;

import org.jspecify.annotations.Nullable;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * Maps unknown properties, such as those in {@code ?sort=}, to 400. Wrong names in repository methods do not get here,
 * because they already fail at startup. Active only when Spring Data is present.
 */
public final class UnknownPropertyMapper implements ExceptionMapper {

    private final WebKitMessages messages;

    public UnknownPropertyMapper(WebKitMessages messages) {
        this.messages = messages;
    }

    @Override
    public @Nullable Mapping map(Exception ex) {
        if (!(ex instanceof PropertyReferenceException)) {
            return null;
        }
        // The message of the exception has the name of the entity, so it only goes to the log.
        return new Mapping(ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, messages.get(WebKitMessages.UNKNOWN_PROPERTY)), false);
    }
}
