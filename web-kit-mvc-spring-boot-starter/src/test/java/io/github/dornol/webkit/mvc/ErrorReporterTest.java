package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import io.github.dornol.webkit.web.ErrorReport;
import io.github.dornol.webkit.web.ErrorReporter;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class ErrorReporterTest {

    @LocalServerPort
    int port;

    @Autowired
    List<ErrorReport> reports;

    @BeforeEach
    void clear() {
        reports.clear();
    }

    private HttpResponse<String> send(String path, String accept) throws Exception {
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Accept", accept).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void reportsUnknownExceptionOnceWithoutQuery() throws Exception {
        send("/unknown?token=secret", "*/*");

        assertThat(reports).singleElement().satisfies(report -> {
            assertThat(report.status()).isEqualTo(500);
            assertThat(report.code()).isEqualTo("INTERNAL_ERROR");
            assertThat(report.exception()).isInstanceOf(IllegalStateException.class);
            assertThat(report.method()).isEqualTo("GET");
            assertThat(report.path()).isEqualTo("/unknown");
            assertThat(report.traceId()).isNull();
        });
    }

    @Test
    void reportsBusinessExceptionWithItsCode() throws Exception {
        send("/external", "*/*");

        assertThat(reports).extracting(ErrorReport::status, ErrorReport::code)
                .containsExactly(tuple(502, "EXTERNAL"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"*/*", "text/html"})
    void reportsFilterErrorsWithTheOriginalPath(String accept) throws Exception {
        send("/filter/throw", accept);
        send("/filter/send", accept);

        assertThat(reports).extracting(ErrorReport::path).containsExactly("/filter/throw", "/filter/send");
        assertThat(reports.get(0).exception()).isInstanceOf(IllegalStateException.class);
        assertThat(reports.get(1).exception()).isNull();
        assertThat(reports.get(1).code()).isEqualTo("SERVICE_UNAVAILABLE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/missing", "/conflict", "/disconnected", "/ok"})
    void ignoresOtherResponses(String path) throws Exception {
        send(path, "*/*");

        assertThat(reports).isEmpty();
    }

    @Test
    void failingReporterDoesNotChangeTheResponse(CapturedOutput output) throws Exception {
        HttpResponse<String> response = send("/unknown", "*/*");

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.body()).contains("\"code\":\"INTERNAL_ERROR\"");
        assertThat(output).contains("ErrorReporter ").contains("reporter is broken");
        assertThat(reports).hasSize(1);
    }

    record TestError(ErrorType type) implements ErrorCode {
        @Override
        public String code() {
            return type.name();
        }

        @Override
        public String message() {
            return "test";
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        List<ErrorReport> reports() {
            return new CopyOnWriteArrayList<>();
        }

        /** Comes first, to show that the next one is still called. */
        @Bean
        @Order(1)
        ErrorReporter brokenReporter() {
            return report -> {
                throw new IllegalStateException("reporter is broken");
            };
        }

        @Bean
        @Order(2)
        ErrorReporter collectingReporter(List<ErrorReport> reports) {
            return reports::add;
        }

        @Bean
        FilterRegistrationBean<Filter> failingFilter() {
            return new FilterRegistrationBean<>((request, response, chain) -> {
                switch (((HttpServletRequest) request).getRequestURI()) {
                    case "/filter/throw" -> throw new IllegalStateException();
                    case "/filter/send" -> ((HttpServletResponse) response).sendError(503);
                    default -> chain.doFilter(request, response);
                }
            });
        }
    }

    @RestController
    static class TestController {

        @GetMapping("/ok")
        String ok() {
            return "ok";
        }

        @GetMapping("/unknown")
        void unknown() {
            throw new IllegalStateException();
        }

        @GetMapping("/external")
        void external() {
            throw new BusinessException(new TestError(ErrorType.EXTERNAL));
        }

        @GetMapping("/conflict")
        void conflict() {
            throw new BusinessException(new TestError(ErrorType.CONFLICT));
        }

        @GetMapping("/disconnected")
        void disconnected() throws IOException {
            throw new IOException("Broken pipe");
        }
    }
}
