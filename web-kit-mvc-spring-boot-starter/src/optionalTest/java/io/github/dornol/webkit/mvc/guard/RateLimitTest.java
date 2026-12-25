package io.github.dornol.webkit.mvc.guard;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.guard.RateLimit;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "web-kit.guard.rate-limit.store=memory", "web-kit.guard.idempotency.store=memory",
        "server.forward-headers-strategy=framework", "springdoc.api-docs.enabled=true"})
class RateLimitTest {

    static final AtomicInteger CALLS = new AtomicInteger();

    @LocalServerPort
    int port;

    final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> send(String method, String path, String user, Map<String, String> headers)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, BodyPublishers.noBody()).header("Accept-Language", "ko");
        if (user != null) {
            request.header("Authorization", "Basic "
                    + Base64.getEncoder().encodeToString((user + ":pw").getBytes()));
        }
        headers.forEach(request::header);
        return client.send(request.build(), BodyHandlers.ofString());
    }

    private int get(String path, String user, String address) throws Exception {
        return send("GET", path, user, Map.of("X-Forwarded-For", address)).statusCode();
    }

    @Test
    void furtherRequestsAreRejected() throws Exception {
        assertThat(get("/limited", null, "192.0.2.1")).isEqualTo(200);
        assertThat(get("/limited", null, "192.0.2.1")).isEqualTo(200);
        int calls = CALLS.get();

        HttpResponse<String> rejected = send("GET", "/limited", null, Map.of("X-Forwarded-For", "192.0.2.1"));

        assertThat(rejected.statusCode()).isEqualTo(429);
        assertThat(rejected.headers().firstValue("Content-Type")).contains("application/problem+json");
        assertThat(Integer.parseInt(rejected.headers().firstValue("Retry-After").orElseThrow())).isBetween(50, 60);
        assertThat(rejected.body()).contains("\"code\":\"TOO_MANY_REQUESTS\"", "요청이 너무 많습니다",
                "\"instance\":\"/limited\"");
        assertThat(CALLS).hasValue(calls);
    }

    @Test
    void usersCountForThemselvesWhereverTheyAre() throws Exception {
        assertThat(get("/limited", "kim", "192.0.2.10")).isEqualTo(200);
        assertThat(get("/limited", "kim", "192.0.2.11")).isEqualTo(200);
        assertThat(get("/limited", "kim", "192.0.2.12")).isEqualTo(429);
        assertThat(get("/limited", "lee", "192.0.2.10")).isEqualTo(200);
        assertThat(get("/limited", null, "192.0.2.10")).isEqualTo(200);
    }

    @Test
    void everyLimitCountsAndPathsBelongTogether() throws Exception {
        assertThat(get("/twice/a", null, "192.0.2.20")).isEqualTo(200);
        assertThat(get("/twice/b", null, "192.0.2.20")).isEqualTo(200);
        assertThat(get("/twice/c", null, "192.0.2.20")).isEqualTo(429);
        Thread.sleep(2100);
        // The one per day has allowed three so far.
        assertThat(get("/twice/d", null, "192.0.2.20")).isEqualTo(200);
        HttpResponse<String> rejected = send("GET", "/twice/e", null, Map.of("X-Forwarded-For", "192.0.2.20"));
        assertThat(rejected.statusCode()).isEqualTo(429);
        assertThat(Integer.parseInt(rejected.headers().firstValue("Retry-After").orElseThrow())).isGreaterThan(80000);
    }

    @Test
    void asynchronousRequestsCountOnce() throws Exception {
        assertThat(get("/async", null, "192.0.2.30")).isEqualTo(200);
        assertThat(get("/async", null, "192.0.2.30")).isEqualTo(200);
        assertThat(get("/async", null, "192.0.2.30")).isEqualTo(429);
    }

    @Test
    void rejectedRequestDoesNotUseUpItsIdempotencyKey() throws Exception {
        Map<String, String> first = Map.of("Idempotency-Key", "a", "X-Forwarded-For", "192.0.2.40");
        String paid = send("POST", "/pay", null, first).body();
        assertThat(paid).startsWith("paid");
        assertThat(send("POST", "/pay", null, first).body()).isEqualTo(paid);

        Map<String, String> second = Map.of("Idempotency-Key", "b", "X-Forwarded-For", "192.0.2.40");
        assertThat(send("POST", "/pay", null, second).statusCode()).isEqualTo(429);
        HttpResponse<String> other = send("POST", "/pay", null,
                Map.of("Idempotency-Key", "b", "X-Forwarded-For", "192.0.2.41"));
        assertThat(other.statusCode()).isEqualTo(200);
        assertThat(other.headers().firstValue("Idempotency-Replayed")).isEmpty();
    }

    @Test
    void documentHasTheError() throws Exception {
        String document = send("GET", "/v3/api-docs", null, Map.of()).body();
        assertThat(document).contains("TOO_MANY_REQUESTS", "There have been too many requests");
        assertThat(document.split("\"429\"")).as("four operations").hasSize(5);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        SecurityFilterChain chain(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                    .httpBasic(Customizer.withDefaults()).csrf(csrf -> csrf.disable()).build();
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

        @RateLimit(requests = 2, per = "1m")
        @GetMapping("/limited")
        String limited() {
            return "ok " + CALLS.incrementAndGet();
        }

        @RateLimit(requests = 2, per = "2s")
        @RateLimit(requests = 3, per = "1d")
        @GetMapping("/twice/{id}")
        String twice(@PathVariable String id) {
            return id;
        }

        @RateLimit(requests = 2, per = "1m")
        @GetMapping("/async")
        Callable<String> async() {
            return () -> "ok";
        }

        @Idempotent
        @RateLimit(requests = 2, per = "1m")
        @PostMapping("/pay")
        String pay() {
            return "paid " + CALLS.incrementAndGet();
        }
    }
}
