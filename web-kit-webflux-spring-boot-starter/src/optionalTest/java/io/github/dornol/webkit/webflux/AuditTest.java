package io.github.dornol.webkit.webflux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import io.github.dornol.webkit.web.audit.AuditRecord;
import io.github.dornol.webkit.web.audit.AuditWriter;
import io.github.dornol.webkit.web.audit.Audited;
import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.guard.RateLimit;
import jakarta.validation.constraints.Positive;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableReactiveMethodSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.userdetails.MapReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, classes = AuditTest.App.class, properties = {
        "web-kit.html-errors=true",
        "web-kit.idempotency.store=memory", "web-kit.rate-limit.store=memory",
        "web-kit.request-logging.enabled=true", "server.forward-headers-strategy=framework"})
@ExtendWith(OutputCaptureExtension.class)
class AuditTest {

    static final List<AuditRecord> RECORDS = new CopyOnWriteArrayList<>();

    @LocalServerPort
    int port;

    @BeforeEach
    void reset() {
        RECORDS.clear();
    }

    private int send(String method, String path, String user, String... headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, BodyPublishers.noBody());
        if (user != null) {
            request.header("Authorization", "Basic "
                    + Base64.getEncoder().encodeToString((user + ":pw").getBytes()));
        }
        if (headers.length > 0) {
            request.headers(headers);
        }
        return HttpClient.newHttpClient().send(request.build(), BodyHandlers.ofString()).statusCode();
    }

    /** The record is written after the response. Waits a little longer to notice a second one. */
    private static AuditRecord onlyRecord() throws Exception {
        for (int i = 0; i < 100 && RECORDS.isEmpty(); i++) {
            Thread.sleep(20);
        }
        Thread.sleep(100);
        assertThat(RECORDS).hasSize(1);
        return RECORDS.get(0);
    }

    @Test
    void recordsWhoDidWhat() throws Exception {
        Instant before = Instant.now();
        assertThat(send("POST", "/orders/7/cancel?token=secret", "kim", "X-Forwarded-For", "192.0.2.1")).isEqualTo(200);

        AuditRecord entry = onlyRecord();
        assertThat(entry).isEqualTo(new AuditRecord(entry.time(), "order.cancel", "kim", "192.0.2.1", "POST",
                "/orders/7/cancel", Map.of("id", "7"), 200, null, entry.traceId()));
        assertThat(entry.traceId()).isNotNull();
        assertThat(entry.time()).isBetween(before, Instant.now());
        assertThat(entry.succeeded()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"/fail/business, 409, SOLD_OUT", "/fail/bug, 500, INTERNAL_ERROR", "/fail/async, 409, SOLD_OUT",
            "/fail/admin, 403, FORBIDDEN", "/fail/invalid?count=0, 400, VALIDATION_FAILED",
            "/fail/invalid?count=x, 400, BAD_REQUEST"})
    void recordsFailuresAsJsonAndAsPage(String path, int status, String code) throws Exception {
        for (String accept : List.of("application/json", "text/html")) {
            RECORDS.clear();
            assertThat(send("GET", path, "kim", "Accept", accept)).isEqualTo(status);
            AuditRecord entry = onlyRecord();
            assertThat(entry.status()).isEqualTo(status);
            assertThat(entry.code()).isEqualTo(code);
            assertThat(entry.user()).isEqualTo("kim");
            assertThat(entry.path()).isEqualTo(path.replaceAll("[?].*", ""));
            assertThat(entry.succeeded()).isFalse();
        }
    }

    @Test
    void worksWithoutLoginAndForAsynchronousMethods() throws Exception {
        assertThat(send("GET", "/async", null)).isEqualTo(200);
        assertThat(onlyRecord()).extracting(AuditRecord::user, AuditRecord::status).containsExactly(null, 200);
    }

    @Test
    void rejectedRequestIsRecordedButARepeatedResponseIsNot() throws Exception {
        assertThat(send("POST", "/pay", "kim", "Idempotency-Key", "a")).isEqualTo(200);
        assertThat(onlyRecord().status()).isEqualTo(200);
        assertThat(send("POST", "/pay", "kim", "Idempotency-Key", "a")).isEqualTo(200);
        assertThat(onlyRecord().status()).isEqualTo(200);

        RECORDS.clear();
        assertThat(send("POST", "/pay", "kim", "Idempotency-Key", "b")).isEqualTo(429);
        assertThat(onlyRecord().code()).isEqualTo("TOO_MANY_REQUESTS");
    }

    @Test
    void otherRequestsHaveNoRecord() throws Exception {
        assertThat(send("GET", "/plain", "kim")).isEqualTo(200);
        assertThat(send("GET", "/nowhere", "kim")).isEqualTo(404);
        assertThat(send("GET", "/async", "nobody")).isEqualTo(401);
        Thread.sleep(200);
        assertThat(RECORDS).isEmpty();
    }

    @Test
    void failedRecordIsInTheLogAndTheUserOnlyThere(CapturedOutput output) throws Exception {
        assertThat(send("GET", "/broken/a", "kim")).isEqualTo(200);
        assertThat(onlyRecord().action()).isEqualTo("broken");
        // Both lines are written after the record, in no fixed order.
        for (int i = 0; i < 50 && !(output.getAll().contains("AuditWriter ")
                && output.getAll().contains("GET /broken/a 200")); i++) {
            Thread.sleep(100);
        }
        assertThat(output.getAll().lines().filter(line -> line.contains("AuditWriter ")))
                .singleElement().asString().contains("ERROR", "action=broken", "user=kim", "name=a");
        assertThat(output.getAll().lines().filter(line -> line.contains("RequestLog ")))
                .isNotEmpty().noneMatch(line -> line.contains("user="));
    }

    @Test
    void clientThatGoesAwayHasNoStatus() throws Exception {
        try (Socket socket = new Socket("localhost", port)) {
            socket.getOutputStream().write("GET /never HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes());
            socket.getOutputStream().flush();
            Thread.sleep(200);
        }
        assertThat(onlyRecord().status()).isNull();
        assertThat(RECORDS.get(0).succeeded()).isFalse();
    }

    @Test
    void mistakesPreventTheStart() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(NoWriter.class).run("--server.port=0"))
                .hasStackTraceContaining("needs an AuditWriter bean");
        assertThatThrownBy(() -> new SpringApplicationBuilder(NoName.class).run("--server.port=0"))
                .hasStackTraceContaining("needs a name for the action");
    }

    enum ShopError implements ErrorCode {
        SOLD_OUT;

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
            return "sold out";
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    @EnableReactiveMethodSecurity
    static class App {

        @Bean
        AuditWriter writer() {
            return entry -> {
                RECORDS.add(entry);
                if (entry.action().equals("broken")) {
                    throw new IllegalStateException("table is gone");
                }
            };
        }

        @Bean
        SecurityWebFilterChain chain(ServerHttpSecurity http, ServerAccessDeniedHandler deniedHandler) {
            return http.authorizeExchange(exchanges -> exchanges.anyExchange().permitAll())
                    .httpBasic(Customizer.withDefaults()).csrf(csrf -> csrf.disable())
                    .exceptionHandling(handling -> handling.accessDeniedHandler(deniedHandler)).build();
        }

        @Bean
        MapReactiveUserDetailsService users() {
            return new MapReactiveUserDetailsService(User.withUsername("kim").password("{noop}pw").build());
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(AuditedController.class)
    static class NoWriter {
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(NamelessController.class)
    static class NoName {

        @Bean
        AuditWriter writer() {
            return RECORDS::add;
        }
    }

    @RestController
    static class AuditedController {

        @Audited("some.action")
        @GetMapping("/audited")
        void audited() {
        }
    }

    @RestController
    static class NamelessController {

        @Audited(" ")
        @GetMapping("/nameless")
        void nameless() {
        }
    }

    @RestController
    static class TestController {

        @Audited("order.cancel")
        @PostMapping("/orders/{id}/cancel")
        String cancel(@PathVariable long id) {
            return "cancelled";
        }

        @Audited("fail")
        @GetMapping("/fail/business")
        String business() {
            throw new BusinessException(ShopError.SOLD_OUT);
        }

        @Audited("fail")
        @GetMapping("/fail/bug")
        String bug() {
            throw new IllegalStateException();
        }

        @Audited("fail")
        @GetMapping("/fail/invalid")
        String invalid(@RequestParam @Positive int count) {
            return "ok";
        }

        @Audited("fail")
        @PreAuthorize("hasRole('ADMIN')")
        @GetMapping("/fail/admin")
        Mono<String> admin() {
            return Mono.just("ok");
        }

        @Audited("fail")
        @GetMapping("/fail/async")
        Mono<String> failLater() {
            return Mono.error(new BusinessException(ShopError.SOLD_OUT));
        }

        @Audited("async")
        @GetMapping("/async")
        Mono<String> async() {
            return Mono.just("ok");
        }

        @Audited("never")
        @GetMapping("/never")
        Mono<String> never() {
            return Mono.never();
        }

        @Idempotent
        @RateLimit(requests = 2, per = "1m")
        @Audited("pay")
        @PostMapping("/pay")
        String pay() {
            return "paid";
        }

        @Audited("broken")
        @GetMapping("/broken/{name}")
        String broken(@PathVariable String name) {
            return "ok";
        }

        @GetMapping("/plain")
        String plain() {
            return "ok";
        }
    }
}
