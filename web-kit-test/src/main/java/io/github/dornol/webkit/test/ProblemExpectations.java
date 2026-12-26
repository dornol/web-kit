package io.github.dornol.webkit.test;

import io.github.dornol.webkit.core.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import org.springframework.test.web.reactive.server.EntityExchangeResult;

/** Checks error responses of web-kit with {@code WebTestClient}. */
public final class ProblemExpectations {

    private ProblemExpectations() {
    }

    /**
     * Expects the response for an error of the application.
     *
     * @param expected the error
     * @return the check, for {@code expectBody().consumeWith}
     */
    public static Consumer<EntityExchangeResult<byte[]>> problem(ErrorCode expected) {
        return consumer((status, body) -> ProblemAssertions.assertProblem(expected, status, body));
    }

    /**
     * Expects an error response with this status and code, for example for the errors of web-kit itself.
     *
     * @param status the expected status
     * @param code the expected code, such as {@code UNAUTHORIZED}
     * @return the check, for {@code expectBody().consumeWith}
     */
    public static Consumer<EntityExchangeResult<byte[]>> problem(int status, String code) {
        return consumer((actual, body) -> ProblemAssertions.assertProblem(status, code, actual, body));
    }

    /**
     * Expects the response for invalid values, with errors for exactly these fields.
     *
     * @param fields the names of the fields, in any order
     * @return the check, for {@code expectBody().consumeWith}
     */
    public static Consumer<EntityExchangeResult<byte[]>> validationFailed(String... fields) {
        return consumer((status, body) ->
                ProblemAssertions.assertValidationFailed(ProblemAssertions.list(fields), status, body));
    }

    private static Consumer<EntityExchangeResult<byte[]>> consumer(Check check) {
        return result -> result.assertWithDiagnostics(() -> {
            byte[] content = result.getResponseBody();
            String body = content != null ? new String(content, StandardCharsets.UTF_8) : "";
            check.accept(result.getStatus().value(), body);
            ProblemAssertions.assertType(result.getResponseHeaders().getContentType(), body);
        });
    }

    @FunctionalInterface
    private interface Check {

        void accept(int status, String body);
    }
}
