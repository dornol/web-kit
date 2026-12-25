package io.github.dornol.webkit.webflux;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

/** With the client that Spring Boot configures, which uses Reactor Netty. */
@SpringBootTest(properties = {"spring.http.clients.read-timeout=500ms", "web-kit.client-logging.enabled=true",
        "web-kit.client-logging.slow-threshold=10s"})
@AutoConfigureWebTestClient
@ExtendWith(OutputCaptureExtension.class)
class WebClientTest {

    static HttpServer server;
    static int closedPort;

    @Autowired
    WebTestClient client;

    @BeforeAll
    static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            if (path.equals("/slow")) {
                sleep();
            }
            if (path.equals("/slow-body") || path.equals("/cut")) {
                exchange.sendResponseHeaders(200, 100);
                exchange.getResponseBody().write("{\"id\":".getBytes());
                exchange.getResponseBody().flush();
                if (path.equals("/slow-body")) {
                    sleep();
                }
            }
            if (path.equals("/other-json")) {
                exchange.sendResponseHeaders(200, 12);
                exchange.getResponseBody().write("{\"id\":\"abc\"}".getBytes());
            }
            if (path.startsWith("/status/")) {
                exchange.sendResponseHeaders(Integer.parseInt(path.substring(8)), -1);
            }
            // Without a response, the connection is just closed.
            exchange.close();
        });
        server.start();
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
    }

    private static void sleep() {
        try {
            Thread.sleep(1500);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    @ParameterizedTest
    @CsvSource({"/status/500, 502", "/status/503, 502", "/closed, 502", "refused, 502", "/cut, 502", "/slow, 504",
            "/slow-body, 504", "/status/400, 500", "/status/404, 500", "/other-json, 500"})
    void statusTellsWhoIsToBlame(String target, int status) {
        for (boolean retry : new boolean[] {false, true}) {
            client.get().uri(uri -> uri.path("/call").queryParam("target", target).queryParam("retry", retry).build())
                    .header("Accept-Language", "en").exchange().expectStatus().isEqualTo(status)
                    .expectBody().jsonPath("$.detail").isEqualTo("An error occurred on the server");
        }
    }

    @Test
    void logsCalls(CapturedOutput output) {
        client.get().uri("/call?target=/status/500").exchange().expectStatus().isEqualTo(502);
        client.get().uri("/call?target=refused").exchange().expectStatus().isEqualTo(502);
        client.get().uri("/impatient").exchange().expectStatus().isEqualTo(500);

        assertThat(output).containsPattern("INFO .*Call GET http://localhost:\\d+/status/500 500 \\d+ms");
        assertThat(output).containsPattern("WARN .*Call GET http://localhost:\\d+/ failed \\d+ms error=");
        assertThat(output).containsPattern("WARN .*Call GET http://localhost:\\d+/slow cancelled \\d+ms");
    }

    /** With a retry, the first attempt is cancelled after its response has arrived. */
    @Test
    void logsEveryAttemptOnce(CapturedOutput output) {
        for (int i = 0; i < 20; i++) {
            client.get().uri("/call?target=/status/500&retry=true").exchange().expectStatus().isEqualTo(502);
        }

        assertThat(output.getAll().lines().filter(line -> line.contains("Call GET "))).hasSize(40)
                .allMatch(line -> line.contains("/status/500 500 "));
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        SecurityWebFilterChain chain(ServerHttpSecurity http) {
            return http.authorizeExchange(exchanges -> exchanges.anyExchange().permitAll()).build();
        }
    }

    record Item(int id) {
    }

    @RestController
    static class TestController {

        private final WebClient client;

        TestController(WebClient.Builder builder) {
            this.client = builder.build();
        }

        private Mono<Item> get(String target) {
            String url = target.equals("refused") ? "http://localhost:" + closedPort + "/"
                    : "http://localhost:" + server.getAddress().getPort() + target;
            return client.get().uri(url).retrieve().bodyToMono(Item.class);
        }

        @GetMapping("/call")
        Mono<Item> call(@RequestParam String target, @RequestParam(defaultValue = "false") boolean retry) {
            return retry ? get(target).retryWhen(Retry.max(1)) : get(target);
        }

        @GetMapping("/impatient")
        Mono<Item> impatient() {
            return get("/slow").timeout(Duration.ofMillis(100));
        }
    }
}
