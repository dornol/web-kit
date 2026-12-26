package io.github.dornol.webkit.mvc.guard;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import io.github.dornol.webkit.web.guard.Idempotent;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** With a real server and a real Redis. */
@Testcontainers
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class IdempotencyTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static final AtomicInteger CALLS = new AtomicInteger();
    static volatile CountDownLatch entered = new CountDownLatch(1);
    static volatile CountDownLatch proceed = new CountDownLatch(1);

    @LocalServerPort
    int port;

    final HttpClient client = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @BeforeEach
    void reset() {
        CALLS.set(0);
        entered = new CountDownLatch(1);
        proceed = new CountDownLatch(1);
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    private HttpRequest.Builder request(String path, String user, String key, String type, String body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", type).header("Accept-Language", "en")
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString((user + ":pw").getBytes()))
                .POST(BodyPublishers.ofString(body));
        return key != null ? builder.header("Idempotency-Key", key) : builder;
    }

    private HttpResponse<String> send(String path, String key, String body) throws Exception {
        return client.send(request(path, "kim", key, "application/json", body).build(), BodyHandlers.ofString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/pay", "/pay-async"})
    void repeatedRequestGetsTheStoredResponse(String path) throws Exception {
        String key = newKey();
        HttpResponse<String> first = send(path, key, "{\"item\":\"책\"}");
        HttpResponse<String> second = send(path, key, "{\"item\":\"책\"}");

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(first.body()).isEqualTo("{\"number\":1,\"item\":\"책\"}");
        assertThat(first.headers().firstValue("Idempotency-Replayed")).isEmpty();
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(second.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertThat(CALLS).hasValue(1);

        // Filters in front, here the one for the trace id, add their headers to every response themselves.
        assertThat(second.headers().allValues("x-trace-id")).hasSize(1)
                .isNotEqualTo(first.headers().allValues("x-trace-id"));

        // Everything but the marker, the date and the cookie is the same, and no header is there twice.
        var expected = new TreeMap<>(first.headers().map());
        var actual = new TreeMap<>(second.headers().map());
        assertThat(expected.remove("set-cookie")).isNotNull();
        for (var headers : List.of(expected, actual)) {
            headers.keySet().removeAll(List.of("idempotency-replayed", "date", "x-trace-id"));
        }
        assertThat(actual).isEqualTo(expected).containsEntry("location", List.of("/payments/1"));
    }

    @Test
    void differentKeysUsersPathsAndMethodsAreIndependent() throws Exception {
        String key = newKey();
        send("/pay", key, "{\"item\":\"a\"}");
        send("/pay", newKey(), "{\"item\":\"a\"}");
        send("/pay-async", key, "{\"item\":\"a\"}");
        HttpResponse<String> otherUser = client.send(
                request("/pay", "lee", key, "application/json", "{\"item\":\"a\"}").build(), BodyHandlers.ofString());

        HttpResponse<String> otherMethod = client.send(request("/pay", "kim", key, "application/json",
                "{\"item\":\"a\"}").PUT(BodyPublishers.ofString("{\"item\":\"a\"}")).build(), BodyHandlers.ofString());

        assertThat(CALLS).hasValue(5);
        assertThat(otherMethod.body()).isEqualTo("changed 5");
        assertThat(otherUser.body()).contains("\"number\":4");
        assertThat(otherUser.headers().firstValue("Idempotency-Replayed")).isEmpty();
    }

    @Test
    void rejectsKeyThatWasUsedForAnotherRequest() throws Exception {
        String key = newKey();
        send("/pay", key, "{\"item\":\"a\"}");

        HttpResponse<String> otherBody = send("/pay", key, "{\"item\":\"b\"}");
        assertThat(otherBody.statusCode()).isEqualTo(422);
        assertThat(otherBody.body()).contains("\"code\":\"IDEMPOTENCY_KEY_REUSED\"", "already been used");
        assertThat(send("/pay?x=1", key, "{\"item\":\"a\"}").statusCode()).isEqualTo(422);
        assertThat(CALLS).hasValue(1);
    }

    @Test
    void requiresKey() throws Exception {
        for (String key : new String[] {null, " ", "x".repeat(256)}) {
            HttpResponse<String> response = send("/pay", key, "{\"item\":\"a\"}");
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(response.body()).contains("\"code\":\"IDEMPOTENCY_KEY_REQUIRED\"");
        }
        assertThat(CALLS).hasValue(0);
    }

    @Test
    void rejectsRepeatedRequestWhileTheFirstIsRunning() throws Exception {
        String key = newKey();
        var first = client.sendAsync(request("/slow", "kim", key, "application/json", "{}").build(),
                BodyHandlers.ofString());
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        HttpResponse<String> second = send("/slow", key, "{}");
        assertThat(second.statusCode()).isEqualTo(409);
        assertThat(second.body()).contains("\"code\":\"IDEMPOTENCY_IN_PROGRESS\"");

        proceed.countDown();
        assertThat(first.get(5, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertThat(send("/slow", key, "{}").statusCode()).isEqualTo(200);
        assertThat(CALLS).hasValue(1);
    }

    @Test
    void processesOnlyOneOfManySimultaneousRequests() throws Exception {
        String key = newKey();
        List<CompletableFuture<HttpResponse<String>>> responses = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            responses.add(client.sendAsync(
                    request("/pay", "kim", key, "application/json", "{\"item\":\"a\"}").build(),
                    BodyHandlers.ofString()));
        }

        for (var response : responses) {
            assertThat(response.get(10, TimeUnit.SECONDS).statusCode()).isIn(201, 409);
        }
        assertThat(CALLS).hasValue(1);
    }

    @Test
    void storesClientErrors() throws Exception {
        String key = newKey();
        HttpResponse<String> first = send("/fail?type=CONFLICT", key, "{}");
        HttpResponse<String> second = send("/fail?type=CONFLICT", key, "{}");

        assertThat(first.statusCode()).isEqualTo(409);
        assertThat(second.body()).isEqualTo(first.body()).contains("\"code\":\"CONFLICT\"");
        assertThat(second.headers().firstValue("Content-Type")).contains("application/problem+json");
        assertThat(CALLS).hasValue(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/fail?type=INTERNAL", "/fail?type=EXTERNAL", "/fail?type=LIMIT_EXCEEDED",
            "/send-error?status=503", "/send-error?status=404"})
    void temporaryErrorsCanBeRepeated(String path) throws Exception {
        String key = newKey();
        HttpResponse<String> first = send(path, key, "{}");
        send(path, key, "{}");

        assertThat(first.statusCode()).isGreaterThanOrEqualTo(400);
        assertThat(first.body()).contains("\"code\":");
        assertThat(CALLS).hasValue(2);
    }

    /** Spring Security answers it outside the filter, and the key must not stay blocked. */
    @Test
    void deniedRequestsCanBeRepeated() throws Exception {
        String key = newKey();
        assertThat(send("/denied", key, "{}").statusCode()).isEqualTo(403);
        assertThat(send("/denied", key, "{}").statusCode()).isEqualTo(403);
        assertThat(CALLS).hasValue(2);
    }

    @Test
    void controllerCanUseTheReader() throws Exception {
        assertThat(send("/reader", newKey(), "{\"item\":\"책\"}").body()).isEqualTo("{\"item\":\"책\"}");
    }

    @Test
    void comparesFormsByTheirFields() throws Exception {
        String key = newKey();
        String form = "application/x-www-form-urlencoded";
        for (String body : List.of("item=a&count=1", "count=1&item=a")) {
            HttpResponse<String> response = client.send(
                    request("/form", "kim", key, form, body).build(), BodyHandlers.ofString());
            assertThat(response.body()).isEqualTo("a1");
        }
        assertThat(client.send(request("/form", "kim", key, form, "item=b&count=1").build(), BodyHandlers.ofString())
                .statusCode()).isEqualTo(422);
        assertThat(CALLS).hasValue(1);
    }

    @Test
    void comparesUploadsByTheirContent() throws Exception {
        String key = newKey();
        List<Integer> statuses = new ArrayList<>();
        for (String[] upload : new String[][] {{"b1", "text"}, {"b2", "text"}, {"b3", "other"}}) {
            String body = "--" + upload[0] + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.txt\""
                    + "\r\n\r\n" + upload[1] + "\r\n--" + upload[0] + "--\r\n";
            statuses.add(client.send(request("/upload", "kim", key, "multipart/form-data; boundary=" + upload[0], body)
                    .build(), BodyHandlers.ofString()).statusCode());
        }

        assertThat(statuses).containsExactly(200, 200, 422);
        assertThat(CALLS).hasValue(1);
    }

    @Test
    void otherMethodsIgnoreTheKey() throws Exception {
        String key = newKey();
        send("/plain", key, "{}");
        assertThat(send("/plain", key, "{}").body()).isEqualTo("2");
    }

    enum TestError implements ErrorCode {
        CONFLICT, INTERNAL, EXTERNAL, LIMIT_EXCEEDED;

        @Override
        public ErrorType type() {
            return ErrorType.valueOf(name());
        }

        @Override
        public String code() {
            return name();
        }

        @Override
        public String message() {
            return "test";
        }
    }

    record Payment(String item) {
    }

    record Receipt(int number, String item) {
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        SecurityFilterChain chain(HttpSecurity http) throws Exception {
            return http.csrf(csrf -> csrf.disable()).httpBasic(Customizer.withDefaults())
                    .authorizeHttpRequests(requests -> requests
                            .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                            .anyRequest().authenticated()).build();
        }

        @Bean
        UserDetailsService users() {
            return new InMemoryUserDetailsManager(
                    User.withUsername("kim").password("{noop}pw").build(),
                    User.withUsername("lee").password("{noop}pw").build());
        }
    }

    @RestController
    static class TestController {

        @Idempotent
        @PostMapping("/pay")
        ResponseEntity<Receipt> pay(@RequestBody Payment payment) {
            int number = CALLS.incrementAndGet();
            return ResponseEntity.created(URI.create("/payments/" + number))
                    .header("Set-Cookie", "a=b").body(new Receipt(number, payment.item()));
        }

        /** The same path as the payment. */
        @Idempotent
        @PutMapping("/pay")
        String change(@RequestBody Payment payment) {
            return "changed " + CALLS.incrementAndGet();
        }

        @Idempotent
        @PostMapping("/pay-async")
        Callable<ResponseEntity<Receipt>> payAsync(@RequestBody Payment payment) {
            return () -> pay(payment);
        }

        @Idempotent
        @PostMapping("/slow")
        String slow() throws InterruptedException {
            CALLS.incrementAndGet();
            entered.countDown();
            proceed.await(10, TimeUnit.SECONDS);
            return "ok";
        }

        @Idempotent
        @PostMapping("/fail")
        void fail(@RequestParam TestError type) {
            CALLS.incrementAndGet();
            throw new BusinessException(type);
        }

        @Idempotent
        @PostMapping("/send-error")
        void sendError(@RequestParam int status, HttpServletResponse response) throws Exception {
            CALLS.incrementAndGet();
            response.sendError(status);
        }

        @Idempotent
        @PostMapping("/denied")
        void denied() {
            CALLS.incrementAndGet();
            throw new AccessDeniedException("no");
        }

        @Idempotent
        @PostMapping(path = "/reader", produces = "text/plain;charset=UTF-8")
        String reader(HttpServletRequest request) throws Exception {
            return request.getReader().lines().collect(Collectors.joining());
        }

        @Idempotent
        @PostMapping("/form")
        String form(@RequestParam String item, @RequestParam int count) {
            CALLS.incrementAndGet();
            return item + count;
        }

        @Idempotent
        @PostMapping("/upload")
        String upload(@RequestParam MultipartFile file) throws Exception {
            CALLS.incrementAndGet();
            return new String(file.getBytes());
        }

        @PostMapping("/plain")
        String plain() {
            return Integer.toString(CALLS.incrementAndGet());
        }
    }
}
