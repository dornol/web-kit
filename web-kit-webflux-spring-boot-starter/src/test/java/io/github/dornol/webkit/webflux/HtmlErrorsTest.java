package io.github.dornol.webkit.webflux;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.core.BusinessException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class HtmlErrorsTest {

    private static final String BROWSER = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";

    @Nested
    @SpringBootTest(classes = App.class, properties = "web-kit.html-errors=true")
    @AutoConfigureWebTestClient
    class Enabled {

        @Autowired
        WebTestClient client;

        /** The page for 404 is a static one of the test, and 409 has none. */
        @Test
        void browsersGetAPage() {
            client.get().uri("/missing").header("Accept", BROWSER).exchange().expectStatus().isNotFound()
                    .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
                    .expectBody(String.class).value(body -> assertThat(body).contains("page for 404"));
            client.get().uri("/business").header("Accept", BROWSER).exchange().expectStatus().isEqualTo(409)
                    .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
                    .expectBody(String.class).value(body -> assertThat(body).contains("status=409"));
        }

        @ParameterizedTest
        @CsvSource({"*/*", "application/json", "'application/json, text/html;q=0.9'"})
        void scriptsStillGetJson(String accept) {
            client.get().uri("/business").header("Accept", accept).exchange().expectStatus().isEqualTo(409)
                    .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
        }
    }

    @Nested
    @SpringBootTest(classes = App.class,
            properties = {"web-kit.html-errors=true", "spring.web.error.whitelabel.enabled=false"})
    @AutoConfigureWebTestClient
    class WithoutAnyPage {

        @Test
        void answersJson(@Autowired WebTestClient client) {
            client.get().uri("/business").header("Accept", BROWSER).exchange().expectStatus().isEqualTo(409)
                    .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
        }
    }

    @Nested
    @SpringBootTest(classes = App.class)
    @AutoConfigureWebTestClient
    class Disabled {

        @Test
        void browsersGetJson(@Autowired WebTestClient client) {
            client.get().uri("/missing").header("Accept", BROWSER).exchange().expectStatus().isNotFound()
                    .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {
    }

    @RestController
    static class TestController {

        @GetMapping("/business")
        String business() {
            throw new BusinessException(WebKitExceptionHandlerTest.Sample.SAMPLE);
        }
    }
}
