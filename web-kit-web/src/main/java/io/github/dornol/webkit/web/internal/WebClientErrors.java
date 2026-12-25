package io.github.dornol.webkit.web.internal;

import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.Exceptions;

/** Does the same as {@link RemoteCallErrors} for WebClient. Active only when it is present. */
public final class WebClientErrors implements ExceptionMapper {

    @Override
    public @Nullable Mapping map(Exception ex) {
        // Retries hide the last failure in an exception of their own.
        Throwable failure = Exceptions.isRetryExhausted(ex) && ex.getCause() != null ? ex.getCause() : ex;
        if (!(failure instanceof WebClientException)) {
            return null;
        }
        HttpStatus status = null;
        if (RemoteCallErrors.hasCause(failure, RemoteCallErrors::isTimeout)) {
            status = HttpStatus.GATEWAY_TIMEOUT;
        }
        else if (failure instanceof WebClientResponseException response && response.getStatusCode().is5xxServerError()
                || RemoteCallErrors.hasCause(failure, IOException.class::isInstance)) {
            status = HttpStatus.BAD_GATEWAY;
        }
        return status != null ? new Mapping(ProblemDetail.forStatus(status), false) : null;
    }
}
