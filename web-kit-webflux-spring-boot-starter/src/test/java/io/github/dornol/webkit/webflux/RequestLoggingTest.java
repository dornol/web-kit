package io.github.dornol.webkit.webflux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.dornol.webkit.core.BusinessException;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {"web-kit.request-logging.enabled=true",
        "web-kit.request-logging.include-query=true", "web-kit.request-logging.slow-threshold=300ms",
        "web-kit.request-logging.exclude-paths=/health/**"})
@ExtendWith(OutputCaptureExtension.class)
class RequestLoggingTest {

    @LocalServerPort
    int port;

    private void send(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build();
        try {
            HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        }
        catch (IOException ex) {
            assertThat(path).isEqualTo("/committed");
        }
    }

    private static List<String> lines(CapturedOutput output) {
        return output.getAll().lines().filter(line -> line.contains("RequestLog ") && line.contains(" : ")).toList();
    }

    private static String onlyLine(CapturedOutput output) throws Exception {
        await().atMost(Duration.ofSeconds(5)).until(() -> !lines(output).isEmpty());
        Thread.sleep(100);
        assertThat(lines(output)).hasSize(1);
        return lines(output).get(0);
    }

    @ParameterizedTest
    @CsvSource({"/ok, 200, ", "/empty-404, 404, ", "/missing, 404, NOT_FOUND", "/business, 409, SAMPLE",
            "/unknown, 500, INTERNAL_ERROR", "/filter/throw, 500, INTERNAL_ERROR", "/committed, 200, INTERNAL_ERROR"})
    void logsOneLineWithTheFinalResult(String path, int status, String code, CapturedOutput output) throws Exception {
        send(path);

        String line = onlyLine(output);
        assertThat(line).contains(" INFO ").containsPattern(
                "GET " + path + " " + status + " \\d+ms" + (code != null ? " code=" + code : "") + "$");
    }

    @Test
    void slowRequestsAreWarnings(CapturedOutput output) throws Exception {
        send("/slow");
        assertThat(onlyLine(output)).contains(" WARN ").contains("GET /slow 200 ");
    }

    @Test
    void masksQueryAndSkipsExcludedPaths(CapturedOutput output) throws Exception {
        send("/health/live");
        send("/ok?page=1&password=abc");
        assertThat(onlyLine(output)).contains("GET /ok?page=1&password=*** 200 ");
    }

    @Test
    void clientThatGoesAwayHasNoStatus(CapturedOutput output) throws Exception {
        try (Socket socket = new Socket("localhost", port)) {
            socket.getOutputStream().write("GET /never HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes());
            socket.getOutputStream().flush();
            Thread.sleep(200);
        }
        assertThat(onlyLine(output)).contains("GET /never cancelled ");
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        WebFilter failingFilter() {
            return (exchange, chain) -> exchange.getRequest().getPath().value().equals("/filter/throw")
                    ? Mono.error(new IllegalStateException()) : chain.filter(exchange);
        }
    }

    @RestController
    static class TestController {

        @GetMapping({"/ok", "/health/live"})
        String ok() {
            return "ok";
        }

        @GetMapping("/empty-404")
        ResponseEntity<Void> empty() {
            return ResponseEntity.notFound().build();
        }

        @GetMapping("/business")
        Mono<String> business() {
            return Mono.error(new BusinessException(WebKitExceptionHandlerTest.Sample.SAMPLE));
        }

        @GetMapping("/unknown")
        String unknown() {
            throw new IllegalStateException();
        }

        @GetMapping(path = "/committed", produces = "text/event-stream")
        Flux<Integer> committed() {
            return Flux.concat(Flux.just(1), Flux.error(new IllegalStateException()));
        }

        @GetMapping("/slow")
        Mono<String> slow() {
            return Mono.just("ok").delayElement(Duration.ofMillis(400));
        }

        @GetMapping("/never")
        Mono<String> never() {
            return Mono.never();
        }
    }
}
