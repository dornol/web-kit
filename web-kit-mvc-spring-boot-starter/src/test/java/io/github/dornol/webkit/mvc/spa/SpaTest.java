package io.github.dornol.webkit.mvc.spa;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {"web-kit.spa.enabled=true",
        "web-kit.request-logging.enabled=true",
        "spring.web.resources.static-locations=classpath:/nowhere/,classpath:/spa/",
        "spring.web.resources.cache.cachecontrol.max-age=365d"})
@ExtendWith(OutputCaptureExtension.class)
class SpaTest {

    private static final String BROWSER = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";

    @LocalServerPort
    int port;

    private static HttpResponse<String> send(int port, String method, String path, String accept, String... headers)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, BodyPublishers.noBody()).header("Accept", accept);
        if (headers.length > 0) {
            request.headers(headers);
        }
        return HttpClient.newHttpClient().send(request.build(), BodyHandlers.ofString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/index.html", "/orders/1", "/orders/1/", "/orders/%ED%95%9C", "/apis"})
    void browsersGetThePageAndAskForItEveryTime(String path) throws Exception {
        HttpResponse<String> response = send(port, "GET", path, BROWSER);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).startsWith("<div id=\"app\">");
        assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/html");
        assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-cache");
    }

    @Test
    void unchangedPageIsNotSentAgain() throws Exception {
        String modified = send(port, "GET", "/orders/1", BROWSER).headers().firstValue("Last-Modified").orElseThrow();
        assertThat(send(port, "GET", "/orders/2", BROWSER, "If-Modified-Since", modified).statusCode()).isEqualTo(304);
        assertThat(send(port, "HEAD", "/orders/1", BROWSER).statusCode()).isEqualTo(200);
    }

    @Test
    void filesStayAsTheyAre() throws Exception {
        HttpResponse<String> script = send(port, "GET", "/assets/app.js", "*/*");
        assertThat(script.body()).startsWith("run()");
        assertThat(script.headers().firstValue("Cache-Control")).hasValue("max-age=31536000");
        assertThat(send(port, "GET", "/LICENSE", BROWSER).body()).startsWith("free");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "GET | /assets/gone.js | */*", "GET | /assets/gone.js | text/html", "GET | /api/nowhere | text/html",
            "GET | /actuator/nowhere | text/html", "GET | /orders/1 | application/json", "GET | /orders/1 | */*",
            "GET | /missing | text/html"})
    void everythingElseIsStillMissing(String method, String path, String accept) throws Exception {
        HttpResponse<String> response = send(port, method, path, accept);

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).contains("\"code\":\"NOT_FOUND\"");
    }

    @Test
    void onlyReadingGetsThePage() throws Exception {
        assertThat(send(port, "POST", "/orders/1", BROWSER).statusCode()).isBetween(404, 405);
    }

    @Test
    void controllersComeFirst() throws Exception {
        assertThat(send(port, "GET", "/hello", BROWSER).body()).isEqualTo("hello");
    }

    /** Has its own address, because lines of the other tests may arrive late. */
    @Test
    void thePageIsNoErrorInTheLog(CapturedOutput output) throws Exception {
        send(port, "GET", "/pages/log", BROWSER);
        for (int i = 0; i < 50 && !output.getAll().contains("GET /pages/log 200"); i++) {
            Thread.sleep(50);
        }
        assertThat(output.getAll().lines().filter(line -> line.contains("pages/log")))
                .anyMatch(line -> line.contains("GET /pages/log 200")).noneMatch(line -> line.contains("NOT_FOUND"));
    }

    @Test
    void startsWithoutThePageAndSaysSo(CapturedOutput output) throws Exception {
        try (var context = new SpringApplicationBuilder(App.class).run("--server.port=0", "--web-kit.spa.enabled=true",
                "--spring.web.resources.static-locations=classpath:/nowhere/")) {
            int port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            assertThat(send(port, "GET", "/orders/1", BROWSER).statusCode()).isEqualTo(404);
            assertThat(send(port, "GET", "/", BROWSER).statusCode()).isEqualTo(404);
        }
        assertThat(output).contains("web-kit.spa.enabled is on, but there is no index.html in [classpath:/nowhere/]");
    }

    @Test
    void isOffByDefaultAndExcludedPathsCanBeReplaced() throws Exception {
        String files = "--spring.web.resources.static-locations=classpath:/spa/";
        try (var context = new SpringApplicationBuilder(App.class).run("--server.port=0", files)) {
            int port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            assertThat(send(port, "GET", "/orders/1", BROWSER).statusCode()).isEqualTo(404);
        }
        try (var context = new SpringApplicationBuilder(App.class).run("--server.port=0", files,
                "--web-kit.spa.enabled=true", "--web-kit.spa.exclude-paths=/rest/**")) {
            int port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            assertThat(send(port, "GET", "/api/1", BROWSER).statusCode()).isEqualTo(200);
            assertThat(send(port, "GET", "/rest/1", BROWSER).statusCode()).isEqualTo(404);
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {
    }

    @RestController
    static class TestController {

        @GetMapping("/hello")
        String hello() {
            return "hello";
        }

        @GetMapping("/missing")
        String missing() {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }
}
