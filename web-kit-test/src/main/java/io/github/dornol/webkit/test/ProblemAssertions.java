package io.github.dornol.webkit.test;

import com.jayway.jsonpath.JsonPath;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.web.internal.Problems;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;

/**
 * Checks error responses of web-kit from any HTTP client. For MockMvc there is {@link ProblemResultMatchers}, and for
 * {@code WebTestClient} there is {@link ProblemExpectations}.
 */
public final class ProblemAssertions {

    private ProblemAssertions() {
    }

    /**
     * Checks that a response is the one for an error of the application.
     *
     * @param expected the error
     * @param status the status of the response
     * @param body the body of the response
     * @throws AssertionError if the status or the code is another one
     */
    public static void assertProblem(ErrorCode expected, int status, String body) {
        assertProblem(Problems.status(expected.type()).value(), expected.code(), status, body);
    }

    /**
     * Checks the status and the code of an error response, for example for the errors of web-kit itself.
     *
     * @param expectedStatus the expected status
     * @param expectedCode the expected code, such as {@code UNAUTHORIZED}
     * @param status the status of the response
     * @param body the body of the response
     * @throws AssertionError if the status or the code is another one
     */
    public static void assertProblem(int expectedStatus, String expectedCode, int status, String body) {
        String code = code(body);
        if (status != expectedStatus || !expectedCode.equals(code)) {
            throw new AssertionError("Expected " + expectedStatus + " " + expectedCode + ", but got " + status + " "
                    + code + ": " + body);
        }
    }

    /**
     * Checks that a response is the one for invalid values, and that exactly these fields have errors.
     *
     * @param fields the names of the fields, in any order
     * @param status the status of the response
     * @param body the body of the response
     * @throws AssertionError if it is another response, or if other fields have errors
     */
    public static void assertValidationFailed(List<String> fields, int status, String body) {
        assertProblem(400, "VALIDATION_FAILED", status, body);
        List<String> actual = JsonPath.read(body, "$.errors[*].field");
        if (!new TreeSet<>(actual).equals(new TreeSet<>(fields))) {
            throw new AssertionError("Expected errors for " + fields + ", but got " + actual + ": " + body);
        }
    }

    static void assertType(@Nullable MediaType type, String body) {
        if (!MediaType.APPLICATION_PROBLEM_JSON.isCompatibleWith(type)) {
            throw new AssertionError("Expected application/problem+json, but got " + type + ": " + body);
        }
    }

    static List<String> list(String... fields) {
        return Arrays.asList(fields);
    }

    private static @Nullable String code(String body) {
        try {
            Object code = JsonPath.read(body, "$.code");
            return code != null ? code.toString() : null;
        }
        catch (RuntimeException ex) {
            // Not JSON, or without a code. The message of the assertion shows the body.
            return null;
        }
    }
}
