package io.github.dornol.webkit.test;

import io.github.dornol.webkit.core.ErrorCode;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultMatcher;

/** Checks error responses of web-kit with MockMvc. */
public final class ProblemResultMatchers {

    private ProblemResultMatchers() {
    }

    /**
     * Expects the response for an error of the application.
     *
     * @param expected the error
     * @return the matcher, for {@code andExpect}
     */
    public static ResultMatcher problem(ErrorCode expected) {
        return matcher((status, body) -> ProblemAssertions.assertProblem(expected, status, body));
    }

    /**
     * Expects an error response with this status and code, for example for the errors of web-kit itself.
     *
     * @param status the expected status
     * @param code the expected code, such as {@code UNAUTHORIZED}
     * @return the matcher, for {@code andExpect}
     */
    public static ResultMatcher problem(int status, String code) {
        return matcher((actual, body) -> ProblemAssertions.assertProblem(status, code, actual, body));
    }

    /**
     * Expects the response for invalid values, with errors for exactly these fields.
     *
     * @param fields the names of the fields, in any order
     * @return the matcher, for {@code andExpect}
     */
    public static ResultMatcher validationFailed(String... fields) {
        return matcher((status, body) ->
                ProblemAssertions.assertValidationFailed(ProblemAssertions.list(fields), status, body));
    }

    private static ResultMatcher matcher(Check check) {
        return result -> {
            MockHttpServletResponse response = result.getResponse();
            String body = response.getContentAsString(StandardCharsets.UTF_8);
            check.accept(response.getStatus(), body);
            String type = response.getContentType();
            ProblemAssertions.assertType(type != null ? MediaType.parseMediaType(type) : null, body);
        };
    }

    @FunctionalInterface
    private interface Check {

        void accept(int status, String body);
    }
}
