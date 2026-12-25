package io.github.dornol.webkit.webflux;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.guard.IdempotencyStore;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

class IdempotencyStoreFailureTest {

    static final AtomicInteger CALLS = new AtomicInteger();

    @BeforeEach
    void reset() {
        CALLS.set(0);
    }

    @Nested
    @SpringBootTest(classes = App.class)
    @Import(BrokenStore.class)
    @AutoConfigureWebTestClient
    class StoreIsDown {

        @Test
        void rejectsWithoutProcessing(@Autowired WebTestClient client) {
            client.post().uri("/count").header("Idempotency-Key", "k").exchange().expectStatus().isEqualTo(503)
                    .expectBody().jsonPath("$.code").isEqualTo("SERVICE_UNAVAILABLE");
            assertThat(CALLS).hasValue(0);
        }
    }

    @Nested
    @SpringBootTest(classes = App.class)
    @Import(FailsAfterwards.class)
    @AutoConfigureWebTestClient
    @ExtendWith(OutputCaptureExtension.class)
    class StoreFailsAfterwards {

        @Test
        void clientStillGetsTheResponse(@Autowired WebTestClient client, CapturedOutput output) {
            client.post().uri("/count").header("Idempotency-Key", "k").exchange().expectStatus().isOk()
                    .expectBody(String.class).isEqualTo("1");
            assertThat(output).contains("Could not store the response of an idempotent request");

            client.post().uri("/fail").header("Idempotency-Key", "k").exchange().expectStatus().isEqualTo(503)
                    .expectBody().jsonPath("$.code").isEqualTo("SERVICE_UNAVAILABLE");
            assertThat(output).containsPattern("WARN .*Could not release an idempotency key");
        }
    }

    static class BrokenStore implements IdempotencyStore {

        @Override
        public @Nullable String putIfAbsent(String key, String value, Duration ttl) {
            throw new IllegalStateException("down");
        }

        @Override
        public boolean replace(String key, String expected, String value, Duration ttl) {
            throw new IllegalStateException("down");
        }

        @Override
        public void remove(String key, String expected) {
            throw new IllegalStateException("down");
        }
    }

    static class FailsAfterwards extends BrokenStore {

        @Override
        public @Nullable String putIfAbsent(String key, String value, Duration ttl) {
            return null;
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        SecurityWebFilterChain chain(ServerHttpSecurity http) {
            return http.csrf(csrf -> csrf.disable())
                    .authorizeExchange(exchanges -> exchanges.anyExchange().permitAll()).build();
        }
    }

    @RestController
    static class TestController {

        @Idempotent
        @PostMapping("/count")
        String count() {
            return Integer.toString(CALLS.incrementAndGet());
        }

        @Idempotent
        @PostMapping("/fail")
        String fail() {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }
}
