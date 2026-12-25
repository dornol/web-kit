package io.github.dornol.webkit.webflux;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.codec.DecodingException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.server.MethodNotAllowedException;
import org.springframework.web.server.MissingRequestValueException;
import org.springframework.web.server.ServerWebInputException;

/**
 * Spring describes the same mistakes of a client with other words in WebFlux than in Spring MVC. Clients should not
 * notice the difference, so use those of Spring MVC. Messages of the application still replace them.
 */
final class SpringDetails {

    private SpringDetails() {
    }

    static void align(ErrorResponse response) {
        String detail = detail(response);
        if (detail != null) {
            response.getBody().setDetail(detail);
        }
    }

    private static @Nullable String detail(ErrorResponse response) {
        if (response instanceof MethodNotAllowedException ex) {
            return "Method '" + ex.getHttpMethod() + "' is not supported.";
        }
        if (response instanceof MissingRequestValueException ex) {
            return switch (ex.getLabel()) {
                case "query parameter" -> "Required parameter '" + ex.getName() + "' is not present.";
                case "request part" -> "Required part '" + ex.getName() + "' is not present.";
                default -> null;
            };
        }
        if (response instanceof ServerWebInputException ex) {
            if (ex.getCause() instanceof TypeMismatchException mismatch && mismatch.getPropertyName() != null) {
                return "Failed to convert '" + mismatch.getPropertyName() + "' with value: '" + mismatch.getValue()
                        + "'";
            }
            // Also the cause if there is no body at all.
            return ex.getCause() instanceof DecodingException ? "Failed to read request" : null;
        }
        return null;
    }
}
