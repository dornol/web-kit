package io.github.dornol.webkit.mvc.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import jakarta.servlet.AsyncContext;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Uses a real server, because MockMvc has neither error dispatches nor asynchronous completion. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {"web-kit.request-logging.enabled=true",
        "web-kit.request-logging.include-query=true", "web-kit.request-logging.slow-threshold=300ms",
        "web-kit.request-logging.exclude-paths=/health/**"})
@ExtendWith(OutputCaptureExtension.class)
class RequestLoggingTest {

    @LocalServerPort
    int port;

    private void send(String path) throws Exception {
        HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static List<String> lines(CapturedOutput output) {
        return output.getAll().lines().filter(line -> line.contains("RequestLog ") && line.contains(" : ")).toList();
    }

    /** The line is written after the response, so wait for it, and then a little for a wrong second one. */
    private static String onlyLine(CapturedOutput output) throws Exception {
        await().atMost(Duration.ofSeconds(5)).until(() -> !lines(output).isEmpty());
        Thread.sleep(100);
        assertThat(lines(output)).hasSize(1);
        return lines(output).get(0);
    }

    @ParameterizedTest
    @CsvSource({"/ok, 200, ", "/empty-404, 404, ", "/missing, 404, NOT_FOUND", "/business, 409, SAMPLE",
            "/unknown, 500, INTERNAL_ERROR", "/filter/throw, 500, INTERNAL_ERROR", "/filter/business, 409, SAMPLE",
            "/filter/send, 503, SERVICE_UNAVAILABLE", "/async/ok, 200, ", "/async/fail, 409, SAMPLE",
            "/async/again, 202, ", "/committed, 200, INTERNAL_ERROR"})
    void logsOneLineWithTheFinalResult(String path, int status, String code, CapturedOutput output) throws Exception {
        send(path);

        String line = onlyLine(output);
        assertThat(line).contains(" INFO ").containsPattern("GET " + path + " " + status + " \\d+ms");
        if (code != null) {
            assertThat(line).endsWith(" code=" + code);
        }
        else {
            assertThat(line).endsWith("ms");
        }
    }

    @ParameterizedTest
    @CsvSource({"/slow", "/async/slow"})
    void slowRequestsAreWarnings(String path, CapturedOutput output) throws Exception {
        send(path);

        assertThat(onlyLine(output)).contains(" WARN ").contains("GET " + path + " 200 ");
    }

    @Test
    void masksQuery(CapturedOutput output) throws Exception {
        send("/ok?page=1&token=my-secret&x=%0Afake");

        assertThat(onlyLine(output)).contains("GET /ok?page=1&token=***&x=%0Afake 200");
        assertThat(output).doesNotContain("my-secret");
    }

    @Test
    void skipsExcludedPaths(CapturedOutput output) throws Exception {
        send("/health/live");
        send("/ok");

        assertThat(onlyLine(output)).contains("GET /ok");
    }

    @Test
    void isOffByDefaultAndWithWebKitDisabled() {
        var runner = new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RequestLoggingAutoConfiguration.class));

        runner.run(context -> assertThat(context).doesNotHaveBean("webKitRequestLoggingFilter"));
        runner.withPropertyValues("web-kit.request-logging.enabled=true")
                .run(context -> assertThat(context).hasBean("webKitRequestLoggingFilter"));
        runner.withPropertyValues("web-kit.request-logging.enabled=true", "web-kit.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean("webKitRequestLoggingFilter"));
    }

    enum SampleError implements ErrorCode {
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

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        FilterRegistrationBean<Filter> failingFilter() {
            return new FilterRegistrationBean<>((request, response, chain) -> {
                switch (((HttpServletRequest) request).getRequestURI()) {
                    case "/filter/throw" -> throw new IllegalStateException();
                    case "/filter/business" -> throw new BusinessException(SampleError.SAMPLE);
                    case "/filter/send" -> ((HttpServletResponse) response).sendError(503);
                    default -> chain.doFilter(request, response);
                }
            });
        }

        /** Starts the asynchronous part a second time, which Spring MVC itself never does. */
        @Bean
        ServletRegistrationBean<HttpServlet> asyncAgain() {
            return new ServletRegistrationBean<>(new HttpServlet() {
                @Override
                protected void doGet(HttpServletRequest request, HttpServletResponse response) {
                    AsyncContext context = request.startAsync();
                    if (request.getDispatcherType() == DispatcherType.REQUEST) {
                        context.dispatch();
                        return;
                    }
                    context.start(() -> {
                        response.setStatus(202);
                        context.complete();
                    });
                }
            }, "/async/again");
        }
    }

    @RestController
    static class TestController {

        @GetMapping({"/ok", "/health/live"})
        String ok() {
            return "ok";
        }

        @GetMapping("/empty-404")
        ResponseEntity<Void> emptyNotFound() {
            return ResponseEntity.notFound().build();
        }

        @GetMapping("/business")
        void business() {
            throw new BusinessException(SampleError.SAMPLE);
        }

        @GetMapping("/unknown")
        void unknown() {
            throw new IllegalStateException();
        }

        /** The status cannot change anymore, and there is no error dispatch. */
        @GetMapping("/committed")
        void committed(HttpServletResponse response) throws Exception {
            response.getWriter().print("partial");
            response.flushBuffer();
            throw new IllegalStateException();
        }

        @GetMapping("/slow")
        String slow() throws InterruptedException {
            Thread.sleep(400);
            return "ok";
        }

        @GetMapping("/async/ok")
        Callable<String> asyncOk() {
            return () -> "ok";
        }

        @GetMapping("/async/slow")
        Callable<String> asyncSlow() {
            return this::slow;
        }

        @GetMapping("/async/fail")
        Callable<String> asyncFail() {
            return () -> {
                throw new BusinessException(SampleError.SAMPLE);
            };
        }
    }
}
