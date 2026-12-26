package io.github.dornol.webkit.webflux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import io.github.dornol.webkit.web.guard.Idempotent;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.userdetails.MapReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** With a real server and a real Redis. */
@Testcontainers
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class IdempotencyTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static final AtomicInteger CALLS = new AtomicInteger();
    static final AtomicInteger FINISHED = new AtomicInteger();
    static final AtomicInteger CANCELLED = new AtomicInteger();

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
        FINISHED.set(0);
        CANCELLED.set(0);
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    private static String credentials(String user) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":pw").getBytes());
    }

    private HttpRequest.Builder request(String path, String user, String key, String type, String body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", type).header("Accept-Language", "en")
                .header("Authorization", credentials(user)).POST(BodyPublishers.ofString(body));
        return key != null ? builder.header("Idempotency-Key", key) : builder;
    }

    private HttpResponse<String> send(String path, String key, String body) throws Exception {
        return client.send(request(path, "kim", key, "application/json", body).build(), BodyHandlers.ofString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/pay", "/stream", "/lines", "/nothing", "/void"})
    void repeatedRequestGetsTheStoredResponse(String path) throws Exception {
        String key = newKey();
        HttpResponse<String> first = send(path, key, "{\"item\":\"책\"}");
        HttpResponse<String> second = send(path, key, "{\"item\":\"책\"}");

        assertThat(first.statusCode()).isBetween(200, 204);
        assertThat(first.headers().firstValue("Idempotency-Replayed")).isEmpty();
        assertThat(second.statusCode()).isEqualTo(first.statusCode());
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(second.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertThat(CALLS).hasValue(1);

        // Filters in front, here the one for the trace id, add their headers to every response themselves.
        assertThat(second.headers().allValues("x-trace-id")).hasSize(1)
                .isNotEqualTo(first.headers().allValues("x-trace-id"));

        // Everything but the marker and the cookie is the same, and no header is there twice.
        var expected = new TreeMap<>(first.headers().map());
        var actual = new TreeMap<>(second.headers().map());
        for (var headers : List.of(expected, actual)) {
            headers.keySet().removeAll(List.of("idempotency-replayed", "set-cookie", "x-trace-id", "date",
                    "transfer-encoding", "content-length"));
        }
        assertThat(actual).isEqualTo(expected);
        if (path.equals("/pay")) {
            assertThat(first.statusCode()).isEqualTo(201);
            assertThat(first.body()).isEqualTo("{\"number\":1,\"item\":\"책\"}");
            assertThat(first.headers().firstValue("set-cookie")).isPresent();
            assertThat(second.headers().firstValue("set-cookie")).isEmpty();
            assertThat(actual).containsEntry("location", List.of("/payments/1"));
        }
    }

    @Test
    void differentKeysUsersAndMethodsAreIndependent() throws Exception {
        String key = newKey();
        send("/pay", key, "{\"item\":\"a\"}");
        send("/pay", newKey(), "{\"item\":\"a\"}");
        HttpResponse<String> otherUser = client.send(
                request("/pay", "lee", key, "application/json", "{\"item\":\"a\"}").build(), BodyHandlers.ofString());

        HttpResponse<String> otherMethod = client.send(request("/pay", "kim", key, "application/json",
                "{\"item\":\"a\"}").PUT(BodyPublishers.ofString("{\"item\":\"a\"}")).build(), BodyHandlers.ofString());

        assertThat(otherMethod.body()).isEqualTo("changed 4");
        assertThat(otherUser.body()).contains("\"number\":3");
        assertThat(otherUser.headers().firstValue("Idempotency-Replayed")).isEmpty();
    }

    @Test
    void rejectsMissingAndReusedKeys() throws Exception {
        for (String key : new String[] {null, " ", "x".repeat(256)}) {
            HttpResponse<String> response = send("/pay", key, "{\"item\":\"a\"}");
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(response.body()).contains("\"code\":\"IDEMPOTENCY_KEY_REQUIRED\"");
        }
        String key = newKey();
        send("/pay", key, "{\"item\":\"a\"}");
        assertThat(send("/pay", key, "{\"item\":\"b\"}").body()).contains("\"code\":\"IDEMPOTENCY_KEY_REUSED\"");
        assertThat(send("/pay?x=1", key, "{\"item\":\"a\"}").statusCode()).isEqualTo(422);
        assertThat(CALLS).hasValue(1);
    }

    @Test
    void processesOnlyOneOfManySimultaneousRequests() throws Exception {
        String key = newKey();
        List<CompletableFuture<HttpResponse<String>>> responses = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            responses.add(client.sendAsync(
                    request("/slow", "kim", key, "application/json", "{}").build(), BodyHandlers.ofString()));
        }

        List<Integer> statuses = new ArrayList<>();
        for (var response : responses) {
            statuses.add(response.get(10, TimeUnit.SECONDS).statusCode());
        }
        assertThat(statuses).containsOnly(200, 409);
        assertThat(CALLS).hasValue(1);
        assertThat(send("/slow", key, "{}").body()).isEqualTo("ok");
        assertThat(CALLS).hasValue(1);
    }

    /** Otherwise the work would stop somewhere in the middle, and the repeated request would do it again. */
    @Test
    void finishesTheWorkWhenTheClientGoesAway() throws Exception {
        String key = newKey();
        try (Socket socket = new Socket("localhost", port)) {
            socket.getOutputStream().write(("POST /slow HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json"
                    + "\r\nAccept-Language: en\r\nAuthorization: " + credentials("kim") + "\r\nIdempotency-Key: " + key
                    + "\r\nContent-Length: 2\r\n\r\n{}").getBytes());
            socket.getOutputStream().flush();
            await().atMost(Duration.ofSeconds(5)).until(() -> CALLS.get() == 1);
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> FINISHED.get() == 1);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            HttpResponse<String> repeated = send("/slow", key, "{}");
            assertThat(repeated.body()).isEqualTo("ok");
            assertThat(repeated.headers().firstValue("Idempotency-Replayed")).contains("true");
        });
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
    @ValueSource(strings = {"/fail?type=INTERNAL", "/fail?type=EXTERNAL", "/fail?type=LIMIT_EXCEEDED", "/denied",
            "/broken-body"})
    void temporaryErrorsCanBeRepeated(String path) throws Exception {
        String key = newKey();
        HttpResponse<String> first = send(path, key, "{}");
        assertThat(send(path, key, "{}").statusCode()).isEqualTo(first.statusCode());

        assertThat(first.statusCode()).isEqualTo(path.equals("/denied") ? 403 : first.statusCode())
                .isGreaterThanOrEqualTo(400);
        assertThat(CALLS).hasValue(2);
    }

    @Test
    void comparesFormsByTheirFields() throws Exception {
        String key = newKey();
        String form = "application/x-www-form-urlencoded";
        for (String body : List.of("item=a&count=1", "count=1&item=a")) {
            assertThat(client.send(request("/form", "kim", key, form, body).build(), BodyHandlers.ofString()).body())
                    .isEqualTo("a1");
        }
        assertThat(client.send(request("/form", "kim", key, form, "item=b&count=1").build(), BodyHandlers.ofString())
                .statusCode()).isEqualTo(422);
        assertThat(CALLS).hasValue(1);
    }

    /** Small parts are in memory, and large ones in files. */
    @ParameterizedTest
    @ValueSource(ints = {1, 1_000_000})
    void comparesUploadsByTheirContent(int size) throws Exception {
        String key = newKey();
        List<Integer> statuses = new ArrayList<>();
        for (String[] upload : new String[][] {{"b1", "x"}, {"b2", "x"}, {"b3", "y"}}) {
            String body = "--" + upload[0] + "\r\nContent-Disposition: form-data; name=\"note\"\r\n\r\nhi\r\n--"
                    + upload[0] + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.txt\"\r\n\r\n"
                    + upload[1].repeat(size) + "\r\n--" + upload[0] + "--\r\n";
            HttpResponse<String> response = client.send(
                    request("/upload", "kim", key, "multipart/form-data; boundary=" + upload[0], body).build(),
                    BodyHandlers.ofString());
            statuses.add(response.statusCode());
            if (response.statusCode() == 200) {
                assertThat(response.body()).isEqualTo("hi a.txt " + size);
            }
        }

        assertThat(statuses).containsExactly(200, 200, 422);
        assertThat(CALLS).hasValue(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 1_000_000})
    void uploadsCanBeSaved(int size) throws Exception {
        String body = "--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.txt\"\r\n"
                + "Content-Type: text/plain\r\n\r\n" + "x".repeat(size) + "\r\n--b--\r\n";
        assertThat(client.send(request("/save", "kim", newKey(), "multipart/form-data; boundary=b", body).build(),
                BodyHandlers.ofString()).body()).isEqualTo("text/plain " + size);
    }

    /** Only work that is protected by its key goes on without the client. */
    @Test
    void otherWorkStopsWhenTheClientGoesAway() throws Exception {
        try (Socket socket = new Socket("localhost", port)) {
            socket.getOutputStream().write(("POST /plain-slow HTTP/1.1\r\nHost: localhost\r\nAuthorization: "
                    + credentials("kim") + "\r\nIdempotency-Key: k\r\nContent-Length: 0\r\n\r\n").getBytes());
            socket.getOutputStream().flush();
            await().atMost(Duration.ofSeconds(5)).until(() -> CALLS.get() == 1);
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> CANCELLED.get() == 1);
    }

    @Test
    void largeBodiesAreRejectedAsWithoutIdempotency() throws Exception {
        String body = "{\"item\":\"" + "x".repeat(300_000) + "\"}";
        assertThat(send("/pay", newKey(), body).statusCode()).isEqualTo(413);
        assertThat(CALLS).hasValue(0);
    }

    @Test
    void otherMethodsIgnoreTheKey() throws Exception {
        String key = newKey();
        send("/plain", key, "{\"item\":\"a\"}");
        assertThat(send("/plain", key, "{\"item\":\"a\"}").body()).isEqualTo("a2");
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

    record Form(String item, int count) {
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        SecurityWebFilterChain chain(ServerHttpSecurity http) {
            return http.csrf(csrf -> csrf.disable()).httpBasic(Customizer.withDefaults())
                    .authorizeExchange(exchanges -> exchanges.anyExchange().authenticated()).build();
        }

        @Bean
        MapReactiveUserDetailsService users() {
            return new MapReactiveUserDetailsService(
                    User.withUsername("kim").password("{noop}pw").build(),
                    User.withUsername("lee").password("{noop}pw").build());
        }
    }

    @RestController
    static class TestController {

        @Idempotent
        @PostMapping("/pay")
        Mono<ResponseEntity<Receipt>> pay(@RequestBody Mono<Payment> payment) {
            return payment.map(body -> {
                int number = CALLS.incrementAndGet();
                return ResponseEntity.created(URI.create("/payments/" + number))
                        .header("Set-Cookie", "a=b").body(new Receipt(number, body.item()));
            });
        }

        /** The same path as the payment. */
        @Idempotent
        @PutMapping("/pay")
        String change(@RequestBody Payment payment) {
            return "changed " + CALLS.incrementAndGet();
        }

        /** Flushes after every line. */
        @Idempotent
        @PostMapping(path = "/lines", produces = "application/x-ndjson")
        Flux<Receipt> lines(@RequestBody Payment payment) {
            return stream(payment);
        }

        @Idempotent
        @PostMapping("/stream")
        Flux<Receipt> stream(@RequestBody Payment payment) {
            CALLS.incrementAndGet();
            return Flux.range(1, 3).map(number -> new Receipt(number, payment.item()));
        }

        @Idempotent
        @PostMapping("/nothing")
        ResponseEntity<Void> nothing() {
            CALLS.incrementAndGet();
            return ResponseEntity.noContent().build();
        }

        @Idempotent
        @PostMapping("/void")
        Mono<Void> nothingAtAll() {
            return Mono.fromRunnable(CALLS::incrementAndGet);
        }

        @Idempotent
        @PostMapping("/slow")
        Mono<String> slow() {
            CALLS.incrementAndGet();
            return Mono.just("ok").delayElement(Duration.ofMillis(700)).doOnNext(ok -> FINISHED.incrementAndGet());
        }

        @Idempotent
        @PostMapping("/fail")
        Mono<Void> fail(@RequestParam TestError type) {
            CALLS.incrementAndGet();
            return Mono.error(new BusinessException(type));
        }

        @Idempotent
        @PostMapping("/denied")
        Mono<Void> denied() {
            CALLS.incrementAndGet();
            return Mono.error(new AccessDeniedException("no"));
        }

        /** Fails while the response is written. */
        @Idempotent
        @PostMapping("/broken-body")
        Flux<Receipt> brokenBody() {
            CALLS.incrementAndGet();
            return Flux.concat(Flux.just(new Receipt(1, "a")), Flux.error(new IllegalStateException()));
        }

        @Idempotent
        @PostMapping("/form")
        String form(Form form) {
            CALLS.incrementAndGet();
            return form.item() + form.count();
        }

        @Idempotent
        @PostMapping("/upload")
        Mono<String> upload(@RequestPart String note, @RequestPart FilePart file) {
            CALLS.incrementAndGet();
            return DataBufferUtils.join(file.content()).map(buffer -> {
                int size = buffer.readableByteCount();
                DataBufferUtils.release(buffer);
                return note + " " + file.filename() + " " + size;
            });
        }

        @Idempotent
        @PostMapping("/save")
        Mono<String> save(@RequestPart FilePart file) throws IOException {
            Path target = Files.createTempFile("upload", null);
            return file.transferTo(target).then(Mono.fromCallable(() -> {
                long size = Files.size(target);
                Files.delete(target);
                return file.headers().getContentType() + " " + size;
            }));
        }

        @PostMapping("/plain-slow")
        Mono<String> plainSlow() {
            CALLS.incrementAndGet();
            return Mono.<String>never().doOnCancel(CANCELLED::incrementAndGet);
        }

        @PostMapping("/plain")
        String plain(@RequestBody Payment payment) {
            return payment.item() + CALLS.incrementAndGet();
        }
    }
}
