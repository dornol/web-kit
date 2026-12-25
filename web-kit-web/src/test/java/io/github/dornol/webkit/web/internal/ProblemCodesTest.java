package io.github.dornol.webkit.web.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatusCode;

class ProblemCodesTest {

    @ParameterizedTest
    @CsvSource({
            "400, BAD_REQUEST", "401, UNAUTHORIZED", "403, FORBIDDEN", "404, NOT_FOUND",
            "405, METHOD_NOT_ALLOWED", "406, NOT_ACCEPTABLE", "409, CONFLICT", "413, CONTENT_TOO_LARGE",
            "415, UNSUPPORTED_MEDIA_TYPE", "422, UNPROCESSABLE_CONTENT", "429, TOO_MANY_REQUESTS",
            "500, INTERNAL_ERROR", "502, BAD_GATEWAY", "503, SERVICE_UNAVAILABLE",
            "418, CLIENT_ERROR", "499, CLIENT_ERROR", "504, GATEWAY_TIMEOUT", "507, INTERNAL_ERROR", "599, INTERNAL_ERROR"})
    void mapsStatusToFixedCode(int status, String code) {
        assertThat(ProblemCodes.of(HttpStatusCode.valueOf(status))).isEqualTo(code);
    }
}
