package io.github.dornol.webkit.mvc.openapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import io.github.dornol.webkit.web.openapi.ApiErrors;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

class OpenApiErrorsTest {

    private static final String PROBLEM = "['content']['application/problem+json']";

    @Nested
    @SpringBootTest(classes = App.class)
    @AutoConfigureMockMvc(addFilters = false)
    class ByDefault {

        @ParameterizedTest
        @ValueSource(strings = {"/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/all", "/swagger-ui.html",
                "/swagger-ui/index.html", "/v3/api-docs/swagger-config"})
        void documentAndUiAreClosed(String path, @Autowired MockMvc mvc) throws Exception {
            mvc.perform(get(path)).andExpect(status().isNotFound());
        }
    }

    @Nested
    @ExtendWith(OutputCaptureExtension.class)
    class Setting {

        private String start(CapturedOutput output, String... properties) {
            try (var context = new SpringApplicationBuilder(Empty.class).properties("server.port=0")
                    .run(properties)) {
                return context.getEnvironment().getProperty("springdoc.api-docs.enabled")
                        + output.getAll().contains("web-kit keeps the OpenAPI document");
            }
        }

        @Test
        void isClosedWithAnExplanation(CapturedOutput output) {
            assertThat(start(output)).isEqualTo("falsetrue");
        }

        @Test
        void applicationDecides(CapturedOutput output) {
            assertThat(start(output, "--springdoc.api-docs.enabled=true")).isEqualTo("truefalse");
            assertThat(start(output, "--springdoc.api-docs.enabled=false")).isEqualTo("falsefalse");
            assertThat(start(output, "--web-kit.enabled=false")).isEqualTo("nullfalse");
        }
    }

    @Nested
    @SpringBootTest(classes = App.class, properties = "springdoc.api-docs.enabled=true")
    @AutoConfigureMockMvc(addFilters = false)
    class Opened {

        @Autowired
        MockMvc mvc;

        private String document(String path) throws Exception {
            return mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        }

        private Map<String, Object> responses(String path, String method) throws Exception {
            return JsonPath.read(document("/v3/api-docs"), "$.paths['" + path + "']." + method + ".responses");
        }

        @Test
        void everyOperationHasInternalError() throws Exception {
            Map<String, Object> responses = responses("/plain", "get");

            assertThat(responses).containsOnlyKeys("200", "500");
            assertThat(JsonPath.<String>read(responses, "$['500']" + PROBLEM + ".schema['$ref']"))
                    .isEqualTo("#/components/schemas/WebKitError");
        }

        @ParameterizedTest
        @ValueSource(strings = {"/v3/api-docs", "/v3/api-docs/all"})
        void schemaIsInEveryDocument(String path) throws Exception {
            String document = document(path);

            assertThat(JsonPath.<String>read(document, "$.components.schemas.WebKitError.properties.code.type"))
                    .isEqualTo("string");
            assertThat(JsonPath.<String>read(document,
                    "$.components.schemas.WebKitError.properties.errors.items.properties.message.type"))
                    .isEqualTo("string");
            assertThat(JsonPath.<Map<String, Object>>read(document, "$.paths['/plain'].get.responses"))
                    .containsKey("500");
        }

        @Test
        void validatedOperationsHaveValidationFailed() throws Exception {
            assertThat(responses("/body", "post")).containsOnlyKeys("200", "400", "500");
            assertThat(responses("/param", "get")).containsOnlyKeys("200", "400", "500");
            assertThat(responses("/handles-errors", "post")).containsOnlyKeys("200", "500");
        }

        @Test
        void declaredErrorsBecomeExamplesOfTheirStatus() throws Exception {
            Map<String, Object> responses = responses("/declared", "post");

            assertThat(responses).containsOnlyKeys("200", "400", "404", "409", "500");
            assertThat(JsonPath.<Map<String, Object>>read(responses, "$['409']" + PROBLEM + ".examples"))
                    .containsOnlyKeys("OUT_OF_STOCK", "SOLD_OUT");
            assertThat(JsonPath.<Map<String, Object>>read(responses, "$['400']" + PROBLEM + ".examples"))
                    .containsOnlyKeys("BAD_COUPON", "VALIDATION_FAILED");
        }

        @Test
        void keepsResponsesOfTheApplication() throws Exception {
            Map<String, Object> responses = responses("/own", "get");

            assertThat(JsonPath.<String>read(responses, "$['500'].description")).isEqualTo("my text");
            assertThat(responses.toString()).doesNotContain("INTERNAL_ERROR");
        }

        /** The mapping from type to status exists twice in web-kit, so compare the document with real answers. */
        @ParameterizedTest
        @EnumSource(ErrorType.class)
        void documentMatchesTheRealResponse(ErrorType type) throws Exception {
            String body = mvc.perform(get("/types/" + type).header("Accept-Language", "en"))
                    .andReturn().getResponse().getContentAsString();
            int status = JsonPath.read(body, "$.status");
            Map<String, Object> responses = responses("/types/{type}", "get");
            Map<String, Object> example = JsonPath.read(responses,
                    "$['" + status + "']" + PROBLEM + ".examples['" + type + "'].value");

            assertThat(JsonPath.<Map<String, Object>>read(body, "$")).containsAllEntriesOf(example);
        }

        @Test
        void automaticExamplesMatchTheRealResponses() throws Exception {
            String invalid = mvc.perform(post("/body").header("Accept-Language", "en")
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse().getContentAsString();
            assertThat(JsonPath.<Map<String, Object>>read(invalid, "$")).containsAllEntriesOf(JsonPath.read(
                    responses("/body", "post"), "$['400']" + PROBLEM + ".examples.VALIDATION_FAILED.value"));

            String failed = mvc.perform(get("/plain").header("Accept-Language", "en"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(JsonPath.<Map<String, Object>>read(failed, "$")).containsAllEntriesOf(JsonPath.read(
                    responses("/plain", "get"), "$['500']" + PROBLEM + ".examples.INTERNAL_ERROR.value"));
        }

        @Test
        void swaggerUiIsOpen() throws Exception {
            mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        }
    }

    @Nested
    @SpringBootTest(classes = {App.class, WrongController.class}, properties = "springdoc.api-docs.enabled=true")
    @AutoConfigureMockMvc(addFilters = false)
    @ExtendWith(OutputCaptureExtension.class)
    class UnknownCode {

        @Test
        void failsWithTheNameOfTheCode(@Autowired MockMvc mvc, CapturedOutput output) throws Exception {
            mvc.perform(get("/v3/api-docs")).andExpect(status().isInternalServerError());

            assertThat(output).contains("has the code OUT_OF_STOK, which");
        }
    }

    enum StockError implements ErrorCode {
        OUT_OF_STOCK(ErrorType.CONFLICT),
        SOLD_OUT(ErrorType.CONFLICT),
        PRODUCT_NOT_FOUND(ErrorType.NOT_FOUND),
        UNUSED(ErrorType.EXTERNAL);

        private final ErrorType type;

        StockError(ErrorType type) {
            this.type = type;
        }

        @Override
        public ErrorType type() {
            return type;
        }

        @Override
        public String code() {
            return name();
        }

        @Override
        public String message() {
            return "text of " + name();
        }
    }

    enum CouponError implements ErrorCode {
        BAD_COUPON;

        @Override
        public ErrorType type() {
            return ErrorType.INVALID;
        }

        @Override
        public String code() {
            return name();
        }

        @Override
        public String message() {
            return "bad coupon";
        }
    }

    /** One code for every type. */
    enum TypeError implements ErrorCode {
        INVALID, UNAUTHENTICATED, PERMISSION_DENIED, NOT_FOUND, CONFLICT, LIMIT_EXCEEDED, EXTERNAL, EXTERNAL_TIMEOUT,
        INTERNAL;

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
            return "text of " + name();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class Empty {
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        GroupedOpenApi all() {
            return GroupedOpenApi.builder().group("all").pathsToMatch("/**").build();
        }
    }

    record Order(@NotBlank String name) {
    }

    @RestController
    static class TestController {

        @GetMapping("/plain")
        String plain() {
            throw new IllegalStateException();
        }

        @PostMapping("/body")
        String body(@Valid @RequestBody Order order) {
            return "ok";
        }

        @GetMapping("/param")
        String param(@RequestParam @Min(1) int size) {
            return "ok";
        }

        @PostMapping("/handles-errors")
        String handlesErrors(@Valid Order order, BindingResult result) {
            return "ok";
        }

        @ApiErrors(type = StockError.class, codes = {"OUT_OF_STOCK", "SOLD_OUT", "PRODUCT_NOT_FOUND"})
        @ApiErrors(type = CouponError.class)
        @PostMapping("/declared")
        String declared(@Valid @RequestBody List<Order> orders) {
            return "ok";
        }

        @ApiResponse(responseCode = "500", description = "my text")
        @GetMapping("/own")
        String own() {
            return "ok";
        }

        @ApiErrors(type = TypeError.class)
        @GetMapping("/types/{type}")
        String type(@PathVariable TypeError type) {
            throw new BusinessException(type);
        }
    }

    @RestController
    static class WrongController {

        @ApiErrors(type = StockError.class, codes = "OUT_OF_STOK")
        @GetMapping("/wrong")
        String wrong() {
            return "ok";
        }
    }
}
