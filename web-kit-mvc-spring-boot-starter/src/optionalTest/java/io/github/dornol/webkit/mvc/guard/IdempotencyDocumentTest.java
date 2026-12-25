package io.github.dornol.webkit.mvc.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.openapi.ApiErrors;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

class IdempotencyDocumentTest {

    private static final String EXAMPLES = "['content']['application/problem+json'].examples";

    private static Map<String, Object> responses(MockMvc mvc, String document, String path) throws Exception {
        String body = mvc.perform(get(document).header("Accept-Language", "ko")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.paths['" + path + "'].post.responses");
    }

    private static Map<String, Object> examples(Map<String, Object> responses, int status) {
        return JsonPath.read(responses, "$['" + status + "']" + EXAMPLES);
    }

    @Nested
    @SpringBootTest(classes = App.class,
            properties = {"springdoc.api-docs.enabled=true", "web-kit.guard.idempotency.store=memory"})
    @AutoConfigureMockMvc
    class WithErrorsOfWebKit {

        @Autowired
        MockMvc mvc;

        @ParameterizedTest
        @ValueSource(strings = {"/v3/api-docs", "/v3/api-docs/all"})
        void errorsJoinTheOthersOfTheSameStatus(String document) throws Exception {
            Map<String, Object> responses = responses(mvc, document, "/pay");

            assertThat(responses).containsOnlyKeys("200", "400", "409", "422", "500");
            assertThat(examples(responses, 400)).containsOnlyKeys("VALIDATION_FAILED", "IDEMPOTENCY_KEY_REQUIRED");
            assertThat(examples(responses, 409)).containsOnlyKeys("ALREADY_PAID", "IDEMPOTENCY_IN_PROGRESS");
            assertThat(examples(responses, 422)).containsOnlyKeys("IDEMPOTENCY_KEY_REUSED");
            assertThat(JsonPath.<String>read(responses,
                    "$['422'].content['application/problem+json'].schema['$ref']"))
                    .isEqualTo("#/components/schemas/WebKitError");
        }

        @Test
        void otherOperationsDoNotHaveThem() throws Exception {
            assertThat(responses(mvc, "/v3/api-docs", "/other")).containsOnlyKeys("200", "500");
        }

        @Test
        void keepsResponsesOfTheApplication() throws Exception {
            Map<String, Object> responses = responses(mvc, "/v3/api-docs", "/own");

            assertThat(JsonPath.<String>read(responses, "$['409'].description")).isEqualTo("my text");
            assertThat(responses.toString()).doesNotContain("IDEMPOTENCY_IN_PROGRESS")
                    .contains("IDEMPOTENCY_KEY_REUSED");
            assertThat(responses(mvc, "/v3/api-docs", "/own-range")).containsOnlyKeys("4XX", "500");
        }

        @Test
        void examplesMatchTheRealResponses() throws Exception {
            Map<String, Object> responses = responses(mvc, "/v3/api-docs", "/pay");

            assertThat(pay(null, "a")).containsAllEntriesOf(
                    JsonPath.read(examples(responses, 400), "$.IDEMPOTENCY_KEY_REQUIRED.value"));
            pay("key", "a");
            assertThat(pay("key", "b")).containsAllEntriesOf(
                    JsonPath.read(examples(responses, 422), "$.IDEMPOTENCY_KEY_REUSED.value"));
        }

        private Map<String, Object> pay(String key, String name) throws Exception {
            var request = post("/pay").header("Accept-Language", "en").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"" + name + "\"}");
            if (key != null) {
                request.header("Idempotency-Key", key);
            }
            String body = mvc.perform(request).andReturn().getResponse().getContentAsString();
            return body.startsWith("{") ? JsonPath.read(body, "$") : Map.of();
        }
    }

    @Nested
    @SpringBootTest(classes = {App.class, OwnHandler.class},
            properties = {"springdoc.api-docs.enabled=true", "web-kit.guard.idempotency.store=memory"})
    @AutoConfigureMockMvc
    class WithHandlerOfTheApplication {

        @Test
        void errorsAreNotDocumented(@Autowired MockMvc mvc) throws Exception {
            assertThat(responses(mvc, "/v3/api-docs", "/pay").toString()).doesNotContain("IDEMPOTENCY_", "WebKitError");
        }
    }

    enum PaymentError implements ErrorCode {
        ALREADY_PAID;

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
            return "already paid";
        }
    }

    record Payment(@NotBlank String name) {
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        GroupedOpenApi all() {
            return GroupedOpenApi.builder().group("all").pathsToMatch("/**").build();
        }

        @Bean
        SecurityFilterChain security(HttpSecurity http) throws Exception {
            return http.csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(requests -> requests.anyRequest().permitAll()).build();
        }
    }

    static class OwnHandler {

        @Bean
        ResponseEntityExceptionHandler ownExceptionHandler() {
            return new ResponseEntityExceptionHandler() {
            };
        }
    }

    @RestController
    static class TestController {

        @Idempotent
        @ApiErrors(type = PaymentError.class)
        @PostMapping("/pay")
        String pay(@Valid @RequestBody Payment payment) {
            return "ok";
        }

        @PostMapping("/other")
        String other() {
            return "ok";
        }

        @Idempotent
        @ApiResponse(responseCode = "409", description = "my text")
        @PostMapping("/own")
        String own() {
            return "ok";
        }

        @Idempotent
        @ApiResponse(responseCode = "4XX", description = "my text")
        @PostMapping("/own-range")
        String ownRange() {
            return "ok";
        }
    }
}
