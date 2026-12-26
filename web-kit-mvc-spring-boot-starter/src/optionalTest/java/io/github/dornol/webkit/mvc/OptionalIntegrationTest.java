package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.stereotype.Service;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Runs with Jakarta Validation, spring-tx and Spring Security on the classpath. */
@SpringBootTest(properties = {"web-kit.request-logging.enabled=true", "web-kit.request-logging.include-user=true"})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class OptionalIntegrationTest {

    private static final String SECRET = "insert into orders values";

    @Autowired
    MockMvc mvc;

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    private static void expectSingleError(ResultActions result, String field, String message) throws Exception {
        expectProblem(result, 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.detail").value("The request is not valid"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(field == null ? jsonPath("$.errors[0].field").doesNotExist()
                        : jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].message").value(message));
    }

    private ResultActions postJson(String path, String json) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void bodyFieldErrorUsesFieldPath() throws Exception {
        expectSingleError(postJson("/orders", "{\"from\":1,\"to\":2,\"items\":[{\"quantity\":0}]}"),
                "items[0].quantity", "1 이상이어야 합니다");
    }

    @Test
    void objectErrorHasNoField() throws Exception {
        expectSingleError(postJson("/orders", "{\"from\":3,\"to\":2,\"items\":[]}"),
                null, "범위가 올바르지 않습니다");
    }

    @Test
    void parameterErrorUsesParameterName() throws Exception {
        expectSingleError(mvc.perform(get("/param").param("size", "0")), "size", "1 이상이어야 합니다");
    }

    @Test
    void listBodyErrorUsesIndex() throws Exception {
        expectSingleError(postJson("/items", "[{\"quantity\":1},{\"quantity\":0}]"),
                "[1].quantity", "1 이상이어야 합니다");
    }

    @Test
    void returnValueErrorIsServerError() throws Exception {
        expectProblem(mvc.perform(get("/return-value")), 500, "INTERNAL_ERROR")
                .andExpect(jsonPath("$.detail").value("An error occurred on the server"))
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    @Test
    void constraintViolationDropsMethodName() throws Exception {
        expectSingleError(mvc.perform(get("/service").param("size", "0")), "size", "1 이상이어야 합니다");
        expectSingleError(mvc.perform(get("/service-bean")), "item.quantity", "1 이상이어야 합니다");
    }

    @Test
    void dataConflictsHideDetails(CapturedOutput output) throws Exception {
        expectProblem(mvc.perform(get("/optimistic-lock")), 409, "CONFLICT")
                .andExpect(jsonPath("$.detail").value("The request conflicts with existing data"));
        assertThat(output).contains(" WARN ").doesNotContain("\tat ");

        expectProblem(mvc.perform(get("/integrity")), 409, "CONFLICT")
                .andExpect(jsonPath("$.detail").value("The request conflicts with existing data"));
        assertThat(output).contains("\tat ").doesNotContain(" ERROR ");
    }

    @Test
    void accessDeniedIsLeftToSecurityFilters(CapturedOutput output) throws Exception {
        mvc.perform(get("/admin").with(user("kim").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/admin").with(user("lee").roles("ADMIN"))).andExpect(status().isOk());

        assertThat(output).doesNotContain(" ERROR ").doesNotContain("INTERNAL_ERROR");
    }

    @Test
    void requestLogContainsUserName(CapturedOutput output) throws Exception {
        mvc.perform(get("/admin").with(user("lee\nfake").roles("ADMIN")));

        assertThat(output).containsPattern("GET /admin 200 \\d+ms user=lee_fake");
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Constraint(validatedBy = ValidRangeValidator.class)
    @interface ValidRange {
        String message() default "범위가 올바르지 않습니다";

        Class<?>[] groups() default {};

        Class<? extends Payload>[] payload() default {};
    }

    static class ValidRangeValidator implements ConstraintValidator<ValidRange, Order> {
        @Override
        public boolean isValid(Order order, ConstraintValidatorContext context) {
            return order.from() <= order.to();
        }
    }

    record Item(@Min(value = 1, message = "1 이상이어야 합니다") int quantity) {
    }

    @ValidRange
    record Order(int from, int to, List<@Valid Item> items) {
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableMethodSecurity
    @Import({TestController.class, TestService.class})
    static class App {
        @Bean
        SecurityFilterChain chain(HttpSecurity http) throws Exception {
            return http.csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(requests -> requests.anyRequest().permitAll()).build();
        }
    }

    @Service
    @Validated
    static class TestService {
        void size(@Min(value = 1, message = "1 이상이어야 합니다") int size) {
        }

        void bean(@Valid Item item) {
        }
    }

    @RestController
    static class TestController {

        private final TestService service;

        TestController(TestService service) {
            this.service = service;
        }

        @PostMapping("/orders")
        void order(@Valid @RequestBody Order order) {
        }

        @PostMapping("/items")
        void items(@RequestBody List<@Valid Item> items) {
        }

        @GetMapping("/param")
        void param(@RequestParam @Min(value = 1, message = "1 이상이어야 합니다") int size) {
        }

        @GetMapping("/return-value")
        @NotNull String returnValue() {
            return null;
        }

        @GetMapping("/service")
        void service(@RequestParam int size) {
            service.size(size);
        }

        @GetMapping("/service-bean")
        void serviceBean() {
            service.bean(new Item(0));
        }

        @GetMapping("/optimistic-lock")
        void optimisticLock() {
            throw new OptimisticLockingFailureException(SECRET);
        }

        @GetMapping("/integrity")
        void integrity() {
            throw new DataIntegrityViolationException(SECRET);
        }

        @GetMapping("/admin")
        @PreAuthorize("hasRole('ADMIN')")
        public String admin() {
            return "ok";
        }
    }
}
