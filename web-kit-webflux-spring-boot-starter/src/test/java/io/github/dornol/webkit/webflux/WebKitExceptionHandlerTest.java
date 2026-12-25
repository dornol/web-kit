package io.github.dornol.webkit.webflux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import io.github.dornol.webkit.web.ErrorReport;
import io.github.dornol.webkit.web.ErrorReporter;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.test.web.reactive.server.WebTestClient.BodyContentSpec;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.WebFilter;
import reactor.core.Exceptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Runs without Jakarta Validation, spring-tx, Spring Security, tracing and WebClient auto-configuration. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@ExtendWith(OutputCaptureExtension.class)
class WebKitExceptionHandlerTest {

    private static final String SECRET = "jdbc-secret-detail";

    @Autowired
    WebTestClient client;

    @Autowired
    List<ErrorReport> reports;

    @BeforeEach
    void reset() {
        reports.clear();
    }

    private BodyContentSpec expectProblem(String path, int status, String code) {
        return client.get().uri(path).exchange().expectStatus().isEqualTo(status)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectHeader().doesNotExist("X-Trace-Id").expectBody()
                .jsonPath("$.status").isEqualTo(status).jsonPath("$.code").isEqualTo(code)
                .jsonPath("$.instance").isEqualTo(path).jsonPath("$.traceId").doesNotExist();
    }

    @ParameterizedTest
    @ValueSource(strings = {"jakarta.validation.ConstraintViolationException",
            "org.springframework.dao.DataIntegrityViolationException", "jakarta.servlet.Servlet",
            "org.springframework.security.access.AccessDeniedException", "io.micrometer.tracing.Span"})
    void optionalDependenciesAreAbsent(String className) {
        assertThrows(ClassNotFoundException.class, () -> Class.forName(className));
    }

    @ParameterizedTest
    @CsvSource({"/thrown, 409, SAMPLE", "/signalled, 409, SAMPLE", "/stream, 409, SAMPLE", "/functional, 409, SAMPLE",
            "/filter/business, 409, SAMPLE", "/filter/unknown, 500, INTERNAL_ERROR", "/unknown, 500, INTERNAL_ERROR",
            "/checked, 500, INTERNAL_ERROR", "/java-error, 500, INTERNAL_ERROR", "/missing, 404, NOT_FOUND"})
    void answersWhereverTheErrorComesFrom(String path, int status, String code, CapturedOutput output) {
        byte[] body = expectProblem(path, status, code).returnResult().getResponseBody();

        assertThat(new String(body)).doesNotContain(SECRET);
        // Only server errors are reported, and everything is logged once.
        assertThat(reports).hasSize(status >= 500 ? 1 : 0);
        assertThat(output.getAll().lines().filter(line -> line.contains(" " + status + " " + code + " "))).hasSize(1);
        assertThat(output).doesNotContain("500 Server Error");
    }

    @Test
    void reportsTheOriginalException() {
        expectProblem("/checked", 500, "INTERNAL_ERROR");

        ErrorReport report = reports.get(0);
        assertThat(report.exception()).isInstanceOf(IOException.class).hasMessage(SECRET);
        assertThat(report.method()).isEqualTo("GET");
        assertThat(report.path()).isEqualTo("/checked");
        assertThat(report.traceId()).isNull();
    }

    @Test
    void handlersOfTheApplicationComeFirst() {
        client.get().uri("/handled").exchange().expectStatus().isOk().expectBody(String.class).isEqualTo("handled");
    }

    @Test
    void dropsHeadersOfTheFailedResponse() {
        client.get().uri("/half-done").exchange().expectStatus().isEqualTo(500)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectHeader().doesNotExist("Content-Encoding");
    }

    /** The status cannot be changed any more, but nobody may think that the response is complete. */
    @Test
    void errorAfterTheResponseHasStarted() {
        assertThrows(Exception.class, () -> client.get().uri("/committed").exchange()
                .expectStatus().isOk().expectBody(String.class).returnResult());

        assertThat(reports).extracting(ErrorReport::code).containsExactly("INTERNAL_ERROR");
    }

    @Test
    void clientDisconnectIsNotLoggedAsError(CapturedOutput output) {
        client.get().uri("/disconnected").exchange().expectStatus().isEqualTo(500);

        assertThat(output).contains("Broken pipe").doesNotContain(" ERROR ").doesNotContain("\tat ");
        assertThat(reports).isEmpty();
    }

    enum Sample implements ErrorCode {
        SAMPLE;

        @Override
        public ErrorType type() {
            return ErrorType.CONFLICT;
        }

        @Override
        public String code() {
            return name();
        }

        @Override
        public String message() {
            return "sample";
        }
    }

    static class HandledException extends RuntimeException {
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({TestController.class, Advice.class})
    static class App {

        @Bean
        List<ErrorReport> reports() {
            return new CopyOnWriteArrayList<>();
        }

        @Bean
        ErrorReporter reporter(List<ErrorReport> reports) {
            return reports::add;
        }

        @Bean
        WebFilter failingFilter() {
            return (exchange, chain) -> switch (exchange.getRequest().getPath().value()) {
                case "/filter/business" -> throw new BusinessException(Sample.SAMPLE);
                case "/filter/unknown" -> Mono.error(new IllegalStateException(SECRET));
                default -> chain.filter(exchange);
            };
        }

        @Bean
        RouterFunction<ServerResponse> functional() {
            return RouterFunctions.route().GET("/functional", request -> {
                throw new BusinessException(Sample.SAMPLE);
            }).build();
        }
    }

    @RestControllerAdvice
    static class Advice {

        @ExceptionHandler
        String handle(HandledException ex) {
            return "handled";
        }
    }

    @RestController
    static class TestController {

        @GetMapping("/thrown")
        Mono<String> thrown() {
            throw new BusinessException(Sample.SAMPLE);
        }

        @GetMapping("/signalled")
        Mono<String> signalled() {
            return Mono.error(new BusinessException(Sample.SAMPLE));
        }

        @GetMapping(path = "/stream", produces = MediaType.APPLICATION_JSON_VALUE)
        Flux<Integer> stream() {
            return Flux.error(new BusinessException(Sample.SAMPLE));
        }

        @GetMapping("/unknown")
        Mono<String> unknown() {
            return Mono.error(new IllegalStateException(SECRET));
        }

        @GetMapping("/checked")
        String checked() {
            throw Exceptions.propagate(new IOException(SECRET));
        }

        @GetMapping("/java-error")
        Mono<String> error() {
            return Mono.error(new AssertionError(SECRET));
        }

        @GetMapping("/handled")
        Mono<String> handled() {
            return Mono.error(new HandledException());
        }

        @GetMapping("/half-done")
        Mono<Void> halfDone(ServerHttpResponse response) {
            response.getHeaders().set("Content-Encoding", "gzip");
            response.getHeaders().setContentType(MediaType.TEXT_PLAIN);
            return Mono.error(new IllegalStateException(SECRET));
        }

        @GetMapping(path = "/committed", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
        Flux<Integer> committed() {
            return Flux.concat(Flux.just(1), Flux.error(new IllegalStateException(SECRET)));
        }

        @GetMapping("/disconnected")
        Mono<String> disconnected() {
            return Mono.error(new IOException("Broken pipe"));
        }
    }
}
