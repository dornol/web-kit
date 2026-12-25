package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.server.ResponseStatusException;

/** Runs without Jakarta Validation, spring-tx and Spring Security on the classpath. */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class WebKitExceptionHandlerTest {

    private static final String SECRET = "jdbc-secret-detail";

    @Autowired
    MockMvc mvc;

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.instance").isNotEmpty())
                .andExpect(jsonPath("$.properties").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"jakarta.validation.ConstraintViolationException",
            "org.springframework.dao.DataIntegrityViolationException",
            "org.springframework.security.access.AccessDeniedException"})
    void optionalDependenciesAreAbsent(String className) {
        assertThrows(ClassNotFoundException.class, () -> Class.forName(className));
    }

    @ParameterizedTest
    @CsvSource({"INVALID, 400", "UNAUTHENTICATED, 401", "PERMISSION_DENIED, 403", "NOT_FOUND, 404",
            "CONFLICT, 409", "LIMIT_EXCEEDED, 429", "EXTERNAL, 502", "EXTERNAL_TIMEOUT, 504", "INTERNAL, 500"})
    void businessExceptionExposesItsCodeAndMessage(ErrorType type, int status, CapturedOutput output)
            throws Exception {
        expectProblem(mvc.perform(get("/business/" + type)), status, "TEST_" + type)
                .andExpect(jsonPath("$.detail").value("메시지 " + type))
                .andExpect(jsonPath("$.instance").value("/business/" + type))
                .andExpect(jsonPath("$.traceId").doesNotExist())
                .andExpect(jsonPath("$.errors").doesNotExist());

        if (status >= 500) {
            assertThat(output).contains(" ERROR ").contains("Caused by: java.lang.IllegalStateException: " + SECRET);
        }
        else {
            assertThat(output).contains(" WARN ").doesNotContain("Caused by");
        }
    }

    @Test
    void addsDataToTheResponse(CapturedOutput output) throws Exception {
        expectProblem(mvc.perform(get("/data")), 409, "TEST_CONFLICT")
                .andExpect(jsonPath("$.available").value(7))
                .andExpect(jsonPath("$.product.id").value("A-100"))
                .andExpect(jsonPath("$.nothing").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.detail").value("메시지 CONFLICT"));

        assertThat(output).contains("Ignoring data \"status\"").contains("Ignoring data \"code\"");
    }

    @Test
    void unknownExceptionHidesItsMessageButLogsIt(CapturedOutput output) throws Exception {
        String body = expectProblem(mvc.perform(get("/unknown")), 500, "INTERNAL_ERROR")
                .andExpect(jsonPath("$.detail").value("An error occurred on the server"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(SECRET).doesNotContain("IllegalStateException");
        assertThat(output).contains(" ERROR ").contains("java.lang.IllegalStateException: " + SECRET)
                .contains("\tat ");
    }

    @Test
    void responseStatusAnnotationUsesReasonFor4xxOnly() throws Exception {
        expectProblem(mvc.perform(get("/annotated/gone")), 410, "CLIENT_ERROR")
                .andExpect(jsonPath("$.detail").value("삭제된 자원입니다"));
        expectProblem(mvc.perform(get("/annotated/no-reason")), 404, "NOT_FOUND")
                .andExpect(jsonPath("$.detail").doesNotExist());
        expectProblem(mvc.perform(get("/annotated/unavailable")), 503, "SERVICE_UNAVAILABLE")
                .andExpect(jsonPath("$.detail").value("An error occurred on the server"));
    }

    @Test
    void responseStatusExceptionUsesReasonFor4xxOnly() throws Exception {
        expectProblem(mvc.perform(get("/status/404")), 404, "NOT_FOUND")
                .andExpect(jsonPath("$.detail").value(SECRET));
        expectProblem(mvc.perform(get("/status/500")), 500, "INTERNAL_ERROR")
                .andExpect(jsonPath("$.detail").value("An error occurred on the server"));
    }

    @Test
    void springMvcExceptionsUseTheSameFormat() throws Exception {
        expectProblem(mvc.perform(get("/no-such-path")), 404, "NOT_FOUND");
        expectProblem(mvc.perform(post("/unknown")), 405, "METHOD_NOT_ALLOWED")
                .andExpect(header().string("Allow", "GET"));
        expectProblem(mvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{broken")),
                400, "BAD_REQUEST");
        expectProblem(mvc.perform(post("/body").contentType(MediaType.TEXT_PLAIN).content("x")),
                415, "UNSUPPORTED_MEDIA_TYPE");
        expectProblem(mvc.perform(get("/param")), 400, "BAD_REQUEST");
        expectProblem(mvc.perform(get("/param").param("size", "abc")), 400, "BAD_REQUEST");
    }

    @Test
    void answersProblemJsonWhateverTheClientAccepts() throws Exception {
        expectProblem(mvc.perform(get("/unknown").accept(MediaType.TEXT_HTML)), 500, "INTERNAL_ERROR");
        expectProblem(mvc.perform(get("/body-csv").accept("text/csv")), 500, "INTERNAL_ERROR");
        expectProblem(mvc.perform(get("/body-csv").accept(MediaType.IMAGE_PNG)), 406, "NOT_ACCEPTABLE");
    }

    @Test
    void keepsCodeOfCustomErrorResponse() throws Exception {
        expectProblem(mvc.perform(get("/custom-code")), 400, "MY_CODE");
    }

    @Test
    void bindingFailureHidesClassNameAndValue() throws Exception {
        String body = expectProblem(mvc.perform(get("/form").param("size", SECRET)), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.detail").value("The request is not valid"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("size"))
                .andExpect(jsonPath("$.errors[0].message").value("The format is not valid"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("java.lang").doesNotContain(SECRET);
    }

    @Test
    void validationLogHidesRejectedValue(CapturedOutput output) throws Exception {
        mvc.perform(get("/form").param("size", SECRET));

        assertThat(output).contains("VALIDATION_FAILED").doesNotContain(SECRET);
    }

    @Test
    void includesTraceIdFromMdc() throws Exception {
        MDC.put("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");

        expectProblem(mvc.perform(get("/unknown")), 500, "INTERNAL_ERROR")
                .andExpect(jsonPath("$.traceId").value("4bf92f3577b34da6a3ce929d0e0e4736"))
                .andExpect(header().string("X-Trace-Id", "4bf92f3577b34da6a3ce929d0e0e4736"));
    }

    @Test
    void omitsTraceIdWithoutTracing() throws Exception {
        expectProblem(mvc.perform(get("/unknown")), 500, "INTERNAL_ERROR")
                .andExpect(jsonPath("$.traceId").doesNotExist())
                .andExpect(header().doesNotExist("X-Trace-Id"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/disconnected/async", "/disconnected/io"})
    void clientDisconnectIsNotLoggedAsError(String path, CapturedOutput output) throws Exception {
        mvc.perform(get(path));

        assertThat(output).doesNotContain(" ERROR ").doesNotContain("\tat ");
    }

    record TestError(ErrorType type) implements ErrorCode {
        @Override
        public String code() {
            return "TEST_" + type;
        }

        @Override
        public String message() {
            return "메시지 " + type;
        }
    }

    record Item(String name) {
    }

    record Form(int size) {
    }

    @ResponseStatus(code = HttpStatus.GONE, reason = "삭제된 자원입니다")
    static class GoneException extends RuntimeException {
    }

    @ResponseStatus(HttpStatus.NOT_FOUND)
    static class NoReasonException extends RuntimeException {
    }

    @ResponseStatus(code = HttpStatus.SERVICE_UNAVAILABLE, reason = SECRET)
    static class UnavailableException extends RuntimeException {
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {
    }

    @RestController
    static class TestController {

        @GetMapping("/business/{type}")
        void business(@PathVariable ErrorType type) {
            throw new BusinessException(new TestError(type), new IllegalStateException(SECRET));
        }

        @GetMapping("/data")
        void data() {
            throw new BusinessException(new TestError(ErrorType.CONFLICT)).data("available", 7)
                    .data("product", Map.of("id", "A-100")).data("nothing", null)
                    .data("status", 200).data("code", "FAKE");
        }

        @GetMapping("/unknown")
        void unknown() {
            throw new IllegalStateException(SECRET);
        }

        @GetMapping("/annotated/{kind}")
        void annotated(@PathVariable String kind) {
            throw switch (kind) {
                case "gone" -> new GoneException();
                case "no-reason" -> new NoReasonException();
                default -> new UnavailableException();
            };
        }

        @GetMapping("/status/{status}")
        void status(@PathVariable int status) {
            throw new ResponseStatusException(HttpStatus.valueOf(status), SECRET);
        }

        @PostMapping("/body")
        void body(@RequestBody Item item) {
        }

        @GetMapping(path = "/body-csv", produces = "text/csv")
        String csv() {
            throw new IllegalStateException(SECRET);
        }

        @GetMapping("/param")
        void param(@RequestParam int size) {
        }

        @GetMapping("/form")
        void form(Form form) {
        }

        @GetMapping("/custom-code")
        void customCode() {
            var ex = new ErrorResponseException(HttpStatus.BAD_REQUEST);
            ex.getBody().setProperty("code", "MY_CODE");
            throw ex;
        }

        @GetMapping("/disconnected/{kind}")
        void disconnected(@PathVariable String kind) throws IOException {
            if (kind.equals("async")) {
                throw new AsyncRequestNotUsableException("gone");
            }
            throw new IOException("Broken pipe");
        }
    }
}
