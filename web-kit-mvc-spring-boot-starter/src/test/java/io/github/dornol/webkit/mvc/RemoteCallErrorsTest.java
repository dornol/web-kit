package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.sun.net.httpserver.HttpServer;
import io.github.dornol.webkit.web.ErrorReport;
import io.github.dornol.webkit.web.ErrorReporter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;

/** Calls a real server, because the exceptions depend on the HTTP client. */
@SpringBootTest
@AutoConfigureMockMvc
class RemoteCallErrorsTest {

    static HttpServer server;
    static int closedPort;

    @Autowired
    MockMvc mvc;

    @Autowired
    List<ErrorReport> reports;

    @BeforeAll
    static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/slow")) {
                sleep(1500);
            }
            if (path.equals("/slow-body")) {
                exchange.sendResponseHeaders(200, 10);
                exchange.getResponseBody().write('a');
                exchange.getResponseBody().flush();
                sleep(1500);
            }
            if (path.equals("/cut")) {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, 100);
                exchange.getResponseBody().write("{\"id\":".getBytes());
                exchange.getResponseBody().flush();
            }
            if (path.equals("/other-json")) {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, 12);
                exchange.getResponseBody().write("{\"id\":\"abc\"}".getBytes(), 0, 12);
            }
            if (path.startsWith("/status/")) {
                byte[] body = "secret of the other server".getBytes();
                exchange.sendResponseHeaders(Integer.parseInt(path.substring(8)), body.length);
                exchange.getResponseBody().write(body);
            }
            // Without a response, the connection is just closed.
            exchange.close();
        });
        server.start();
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    @BeforeEach
    void reset() {
        reports.clear();
    }

    @ParameterizedTest
    @CsvSource({
            "/status/500, 502, BAD_GATEWAY",
            "/status/503, 502, BAD_GATEWAY",
            "/status/504, 502, BAD_GATEWAY",
            "/closed, 502, BAD_GATEWAY",
            "refused, 502, BAD_GATEWAY",
            "/slow, 504, GATEWAY_TIMEOUT",
            "/status/400, 500, INTERNAL_ERROR",
            "/status/404, 500, INTERNAL_ERROR"})
    void statusTellsWhoIsToBlame(String target, int status, String code) throws Exception {
        for (String client : List.of("jdk", "simple", "template")) {
            reports.clear();
            var response = mvc.perform(get("/call").param("client", client).param("target", target)
                    .header("Accept-Language", "en")).andReturn().getResponse();

            assertThat(response.getStatus()).as(client).isEqualTo(status);
            assertThat(response.getContentAsString()).contains("\"code\":\"" + code + "\"",
                    "\"detail\":\"An error occurred on the server\"").doesNotContain("secret", "localhost");
            assertThat(reports).extracting(ErrorReport::code).containsExactly(code);
        }
    }

    /** The JDK client only says that the connection was closed. */
    @ParameterizedTest
    @CsvSource({"jdk, 502", "simple, 504", "template, 504"})
    void timeoutWithinTheBody(String client, int status) throws Exception {
        assertThat(mvc.perform(get("/call").param("client", client).param("target", "/slow-body"))
                .andReturn().getResponse().getStatus()).isEqualTo(status);
    }

    /** HttpURLConnection does not notice that the body has been cut off, so it is left out. */
    @ParameterizedTest
    @CsvSource({"jdk, /cut, 502", "jdk, /other-json, 500", "simple, /other-json, 500"})
    void brokenConnectionDiffersFromUnexpectedJson(String client, String target, int status) throws Exception {
        assertThat(mvc.perform(get("/json").param("client", client).param("target", target))
                .andReturn().getResponse().getStatus()).isEqualTo(status);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        List<ErrorReport> reports() {
            return new CopyOnWriteArrayList<>();
        }

        @Bean
        ErrorReporter reporter(List<ErrorReport> reports) {
            return reports::add;
        }
    }

    @RestController
    static class TestController {

        @GetMapping("/call")
        String call(@RequestParam String client, @RequestParam String target) {
            String url = target.equals("refused") ? "http://localhost:" + closedPort + "/"
                    : "http://localhost:" + server.getAddress().getPort() + target;
            if (client.equals("template")) {
                return new RestTemplate(simple()).getForObject(url, String.class);
            }
            return RestClient.builder().requestFactory(client.equals("jdk") ? jdk() : simple()).build()
                    .get().uri(url).retrieve().body(String.class);
        }

        @GetMapping("/json")
        Item json(@RequestParam String client, @RequestParam String target) {
            return RestClient.builder().requestFactory(client.equals("jdk") ? jdk() : simple()).build().get()
                    .uri("http://localhost:" + server.getAddress().getPort() + target).retrieve().body(Item.class);
        }

        record Item(int id) {
        }

        private static ClientHttpRequestFactory jdk() {
            var factory = new JdkClientHttpRequestFactory();
            factory.setReadTimeout(Duration.ofMillis(500));
            return factory;
        }

        private static ClientHttpRequestFactory simple() {
            var factory = new SimpleClientHttpRequestFactory();
            factory.setReadTimeout(Duration.ofMillis(500));
            return factory;
        }
    }
}
