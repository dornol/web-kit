package io.github.dornol.webkit.test;

import static io.github.dornol.webkit.test.ProblemAssertions.assertProblem;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.test.good.CouponError;
import io.github.dornol.webkit.test.good.OrderError;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.client.MockMvcWebTestClient;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;

/** With the real responses of web-kit, so that a change of their format is noticed. */
@SpringBootTest
class ProblemsTest {

    MockMvc mvc;
    WebTestClient client;

    @BeforeEach
    void create(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        client = MockMvcWebTestClient.bindTo(mvc).build();
    }

    @Test
    void mockMvc() throws Exception {
        mvc.perform(get("/sold-out")).andExpect(ProblemResultMatchers.problem(OrderError.SOLD_OUT));
        mvc.perform(get("/nowhere")).andExpect(ProblemResultMatchers.problem(404, "NOT_FOUND"));
        mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":0}"))
                .andExpect(ProblemResultMatchers.validationFailed("quantity", "product"));
    }

    @Test
    void mockMvcFails() throws Exception {
        var soldOut = mvc.perform(get("/sold-out"));
        assertThatThrownBy(() -> soldOut.andExpect(ProblemResultMatchers.problem(CouponError.COUPON_EXPIRED)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContainingAll("Expected 409 COUPON_EXPIRED, but got 409 SOLD_OUT", "\"detail\"");
        assertThatThrownBy(() -> soldOut.andExpect(ProblemResultMatchers.validationFailed("product")))
                .isInstanceOf(AssertionError.class);
        var ok = mvc.perform(get("/ok"));
        assertThatThrownBy(() -> ok.andExpect(ProblemResultMatchers.problem(OrderError.SOLD_OUT)))
                .isInstanceOf(AssertionError.class).hasMessageContaining("but got 200 null: fine");
        var fake = mvc.perform(get("/fake"));
        assertThatThrownBy(() -> fake.andExpect(ProblemResultMatchers.problem(200, "SOLD_OUT")))
                .isInstanceOf(AssertionError.class).hasMessageContaining("Expected application/problem+json");
    }

    @Test
    void webTestClient() {
        client.get().uri("/sold-out").exchange().expectBody()
                .consumeWith(ProblemExpectations.problem(OrderError.SOLD_OUT));
        client.get().uri("/nowhere").exchange().expectBody()
                .consumeWith(ProblemExpectations.problem(404, "NOT_FOUND"));
        client.post().uri("/orders").contentType(MediaType.APPLICATION_JSON).bodyValue("{\"quantity\":0}").exchange()
                .expectBody().consumeWith(ProblemExpectations.validationFailed("product", "quantity"));

        var ok = client.get().uri("/ok").exchange().expectBody();
        assertThatThrownBy(() -> ok.consumeWith(ProblemExpectations.problem(OrderError.SOLD_OUT)))
                .isInstanceOf(AssertionError.class).hasMessageContaining("but got 200 null");
    }

    @Test
    void anyOtherClient() {
        assertProblem(OrderError.SOLD_OUT, 409, "{\"code\":\"SOLD_OUT\"}");
        assertThatThrownBy(() -> assertProblem(OrderError.SOLD_OUT, 500, "{\"code\":\"SOLD_OUT\"}"))
                .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> assertProblem(OrderError.SOLD_OUT, 409, "")).isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> ProblemAssertions.assertValidationFailed(List.of("name"), 400,
                "{\"code\":\"VALIDATION_FAILED\",\"errors\":[{\"field\":\"name\"},{\"field\":\"age\"}]}"))
                .isInstanceOf(AssertionError.class).hasMessageContaining("Expected errors for [name]");
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {
    }

    @RestController
    static class TestController {

        @GetMapping("/sold-out")
        String soldOut() {
            throw new BusinessException(OrderError.SOLD_OUT);
        }

        @GetMapping("/ok")
        String ok() {
            return "fine";
        }

        @GetMapping("/fake")
        Map<String, String> fake() {
            return Map.of("code", "SOLD_OUT");
        }

        @PostMapping("/orders")
        void order(@Valid @RequestBody Order order) {
        }
    }

    record Order(@NotBlank String product, @Positive int quantity) {
    }
}
