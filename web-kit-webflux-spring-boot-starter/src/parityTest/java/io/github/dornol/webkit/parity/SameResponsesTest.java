package io.github.dornol.webkit.parity;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.guard.RateLimit;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.server.ResponseStatusException;

/** Clients must not notice whether a service uses Spring MVC or WebFlux. */
class SameResponsesTest {

    static final HttpClient CLIENT = HttpClient.newHttpClient();
    static ConfigurableApplicationContext mvc;
    static ConfigurableApplicationContext webflux;

    @BeforeAll
    static void start() {
        mvc = start(WebApplicationType.SERVLET);
        webflux = start(WebApplicationType.REACTIVE);
        assertThat(mvc.containsBean("dispatcherServlet")).isTrue();
        assertThat(webflux.containsBean("webHandler")).isTrue();
    }

    private static ConfigurableApplicationContext start(WebApplicationType type) {
        return new SpringApplicationBuilder(App.class).web(type)
                .properties("server.port=0", "web-kit.guard.idempotency.store=memory",
                        "web-kit.guard.rate-limit.store=memory").run();
    }

    @AfterAll
    static void stop() {
        mvc.close();
        webflux.close();
    }

    record Response(int status, Map<String, List<String>> headers, String body) {
    }

    private static Response send(ConfigurableApplicationContext app, String method, String path, String language,
            Map<String, String> headers, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(
                URI.create("http://localhost:" + app.getEnvironment().getProperty("local.server.port") + path))
                .method(method, body != null ? BodyPublishers.ofString(body) : BodyPublishers.noBody());
        headers.forEach(request::header);
        if (!language.isEmpty()) {
            request.header("Accept-Language", language);
        }
        HttpResponse<String> response = CLIENT.send(request.build(), BodyHandlers.ofString());
        Map<String, List<String>> compared = new TreeMap<>();
        for (String name : List.of("content-type", "allow", "accept-patch", "location",
                "idempotency-replayed", "retry-after")) {
            compared.put(name, response.headers().allValues(name).stream()
                    .flatMap(value -> Arrays.stream(value.split(", *"))).sorted().toList());
        }
        return new Response(response.statusCode(), compared, response.body());
    }

    private static Response expectSame(String method, String path, String language, Map<String, String> headers,
            String body) throws Exception {
        Response expected = send(mvc, method, path, language, headers, body);
        assertThat(send(webflux, method, path, language, headers, body)).isEqualTo(expected);
        return expected;
    }

    @ParameterizedTest
    @CsvSource({"/business/INVALID, 400", "/business/CONFLICT, 409", "/business/EXTERNAL_TIMEOUT, 504", "/data, 409",
            "/unknown, 500", "/annotated/reason, 410", "/annotated/none, 404", "/status/404, 404", "/status/503, 503",
            "/custom, 400", "/remote, 502", "/conflict, 409", "/violation, 400", "/missing, 404", "/missing/a%20b, 404",
            "/param, 400", "/param?size=abc, 400", "/param?size=, 400", "/param?size=11, 400", "/header, 400", "/cookie, 400", "/renamed?page-size=x, 400",
            "/number/abc, 400", "/form?name=&size=1, 400", "/form?name=a&size=abc, 400", "/form?name=a&size=99, 400"})
    void sameErrors(String path, int status) throws Exception {
        for (String language : List.of("en", "ko", "fr", "")) {
            Response response = expectSame("GET", path, language, Map.of(), null);
            assertThat(response.status()).isEqualTo(status);
            assertThat(response.body()).contains("\"code\":", "\"instance\":");
        }
    }

    @ParameterizedTest
    // One mistake each, because validators do not keep an order.
    @ValueSource(strings = {"{\"name\":\"\"}", "{\"name\":\"a\",\"items\":[{\"name\":\"\"}]}", "{broken", "", "{\"name\":{}}", "[]"})
    void sameErrorsForBodies(String body) throws Exception {
        Map<String, String> json = Map.of("Content-Type", "application/json");
        assertThat(expectSame("POST", "/body", "ko", json, body).status()).isEqualTo(400);
        assertThat(expectSame("POST", "/list", "en", json, "[{\"name\":\"\"}]").status()).isEqualTo(400);
    }

    @ParameterizedTest
    @CsvSource({"POST, /unknown, text/plain, */*, 405", "DELETE, /body, text/plain, */*, 405",
            "POST, /body, text/plain;charset=UTF-8, */*, 415", "GET, /text, text/plain, image/png, 406",
            "GET, /unknown, text/plain, text/html, 500", "GET, /text-fails, text/plain, text/plain, 500"})
    void sameErrorsForMediaTypes(String method, String path, String type, String accept, int status)
            throws Exception {
        Response response = expectSame(method, path, "en", Map.of("Content-Type", type, "Accept", accept), "x");
        assertThat(response.status()).isEqualTo(status);
        assertThat(response.headers().get("content-type")).containsExactly("application/problem+json");
    }

    @ParameterizedTest
    @CsvSource({"/pay, 201", "/pay?fail=true, 409", "/pay?fail=x, 400"})
    void sameIdempotency(String path, int status) throws Exception {
        Map<String, String> headers = Map.of("Content-Type", "application/json", "Idempotency-Key", path);

        assertThat(expectSame("POST", path, "ko", headers, "{\"name\":\"a\"}").status()).isEqualTo(status);
        Response repeated = expectSame("POST", path, "ko", headers, "{\"name\":\"a\"}");
        assertThat(repeated.status()).isEqualTo(status);
        assertThat(repeated.headers().get("idempotency-replayed")).containsExactly("true");
        assertThat(expectSame("POST", path, "ko", headers, "{\"name\":\"b\"}").status()).isEqualTo(422);
        assertThat(expectSame("POST", path, "ko", Map.of("Content-Type", "application/json"), "{\"name\":\"b\"}")
                .status()).isEqualTo(400);
    }

    @Test
    void sameRateLimit() throws Exception {
        assertThat(expectSame("GET", "/limited", "ko", Map.of(), null).status()).isEqualTo(200);
        Response rejected = expectSame("GET", "/limited", "ko", Map.of(), null);
        assertThat(rejected.status()).isEqualTo(429);
        assertThat(rejected.headers().get("retry-after")).isNotEmpty();
    }

    record TestError(ErrorType type) implements ErrorCode {
        @Override
        public String code() {
            return "TEST_" + type;
        }

        @Override
        public String message() {
            return "메시지 {0}";
        }
    }

    record Item(@NotBlank String name) {
    }

    /** Validators that are called directly use the locale of the server in WebFlux, so the text is a fixed one. */
    record Named(@NotBlank(message = "이름이 없습니다") String name) {
    }

    record Order(@NotBlank String name, @Size(max = 1) List<@Valid Item> items) {
    }

    record Form(@NotBlank String name, @Max(10) int size) {
    }

    @ResponseStatus(code = HttpStatus.GONE, reason = "삭제된 자원입니다")
    static class GoneException extends RuntimeException {
    }

    @ResponseStatus(HttpStatus.NOT_FOUND)
    static class NoReasonException extends RuntimeException {
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {
    }

    @RestController
    static class TestController {

        /** A day, so that both servers most likely give the same number of seconds. */
        @RateLimit(requests = 1, per = "1d")
        @GetMapping("/limited")
        String limited() {
            return "ok";
        }

        private final Validator validator;

        TestController(Validator validator) {
            this.validator = validator;
        }

        @GetMapping("/business/{type}")
        String business(@PathVariable ErrorType type) {
            throw new BusinessException(new TestError(type)).args(1);
        }

        @GetMapping("/data")
        String data() {
            throw new BusinessException(new TestError(ErrorType.CONFLICT)).data("available", 7)
                    .data("product", Map.of("id", "A-100"));
        }

        @GetMapping("/unknown")
        String unknown() {
            throw new IllegalStateException("secret");
        }

        @GetMapping("/annotated/{kind}")
        String annotated(@PathVariable String kind) {
            throw kind.equals("reason") ? new GoneException() : new NoReasonException();
        }

        @GetMapping("/status/{status}")
        String status(@PathVariable int status) {
            throw new ResponseStatusException(HttpStatus.valueOf(status), "reason");
        }

        @GetMapping("/custom")
        String custom() {
            var ex = new ErrorResponseException(HttpStatus.BAD_REQUEST);
            ex.getBody().setProperty("code", "MY_CODE");
            throw ex;
        }

        @GetMapping("/remote")
        String remote() {
            throw new ResourceAccessException("down", new ConnectException("refused"));
        }

        @GetMapping("/conflict")
        String conflict() {
            throw new DataIntegrityViolationException("duplicate key");
        }

        @GetMapping("/violation")
        String violation() {
            throw new ConstraintViolationException(validator.validate(new Named("")));
        }

        @GetMapping("/param")
        String param(@RequestParam @Max(10) int size) {
            return "ok";
        }

        @GetMapping("/header")
        String header(@RequestHeader("X-Tenant") String tenant) {
            return "ok";
        }

        @GetMapping("/cookie")
        String cookie(@CookieValue String session) {
            return "ok";
        }

        @GetMapping("/renamed")
        String renamed(@RequestParam("page-size") int size) {
            return "ok";
        }

        @GetMapping("/number/{id}")
        String number(@PathVariable int id) {
            return "ok";
        }

        @GetMapping("/form")
        String form(@Valid Form form) {
            return "ok";
        }

        @PostMapping("/body")
        String body(@Valid @RequestBody Order order) {
            return "ok";
        }

        @PostMapping("/list")
        String list(@RequestBody List<@Valid Item> items) {
            return "ok";
        }

        @GetMapping(path = "/text", produces = "text/plain")
        String text() {
            return "ok";
        }

        @GetMapping(path = "/text-fails", produces = "text/plain")
        String textFails() {
            throw new IllegalStateException("secret");
        }

        @Idempotent
        @PostMapping("/pay")
        @ResponseStatus(HttpStatus.CREATED)
        Item pay(@RequestBody Item item, @RequestParam(defaultValue = "false") boolean fail) {
            if (fail) {
                throw new BusinessException(new TestError(ErrorType.CONFLICT));
            }
            return item;
        }
    }
}
