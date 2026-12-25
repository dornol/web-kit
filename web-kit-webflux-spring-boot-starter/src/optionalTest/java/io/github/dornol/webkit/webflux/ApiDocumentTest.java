package io.github.dornol.webkit.webflux;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.openapi.ApiErrors;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

class ApiDocumentTest {

    @Nested
    @SpringBootTest(classes = App.class,
            properties = {"springdoc.api-docs.enabled=true", "web-kit.guard.idempotency.store=memory"})
    @AutoConfigureWebTestClient
    class Open {

        @Test
        void containsTheErrors(@Autowired WebTestClient client) {
            String document = client.get().uri("/v3/api-docs").exchange().expectStatus().isOk()
                    .expectBody(String.class).returnResult().getResponseBody();

            Map<String, Object> responses = JsonPath.read(document, "$.paths['/orders'].post.responses");
            assertThat(responses).containsKeys("200", "409", "422");
            assertThat(JsonPath.<Object>read(responses, "$['409']").toString())
                    .contains("OUT_OF_STOCK", "IDEMPOTENCY_IN_PROGRESS");
            assertThat(JsonPath.<List<String>>read(document, "$.paths['/orders'].post.parameters[*].name"))
                    .containsExactly("Idempotency-Key");
        }
    }

    @Nested
    @SpringBootTest(classes = App.class, properties = "web-kit.guard.idempotency.store=memory")
    @AutoConfigureWebTestClient
    class ByDefault {

        @Test
        void isClosed(@Autowired WebTestClient client) {
            client.get().uri("/v3/api-docs").exchange().expectStatus().isNotFound();
        }
    }

    enum OrderError implements ErrorCode {
        OUT_OF_STOCK;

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
            return "out of stock";
        }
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

    @RestController
    static class TestController {

        @Idempotent
        @ApiErrors(type = OrderError.class)
        @PostMapping("/orders")
        Mono<String> order() {
            return Mono.just("ok");
        }
    }
}
