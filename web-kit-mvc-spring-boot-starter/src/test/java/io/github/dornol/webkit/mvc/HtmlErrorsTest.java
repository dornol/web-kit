package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import io.github.dornol.webkit.web.ErrorReport;
import io.github.dornol.webkit.web.ErrorReporter;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.View;

/** Error dispatches need a real server; MockMvc does not perform them. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {"web-kit.html-errors=true", "web-kit.request-logging.enabled=true"})
@ExtendWith(OutputCaptureExtension.class)
class HtmlErrorsTest {

    private static final String CHROME = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,"
            + "image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7";

    @LocalServerPort
    int port;

    @Autowired
    List<ErrorReport> reports;

    @BeforeEach
    void reset() {
        reports.clear();
    }

    private HttpResponse<String> send(String method, String path, String accept, String language) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody()).header("Accept", accept)
                .header("Accept-Language", language).build(), HttpResponse.BodyHandlers.ofString());
    }

    @ParameterizedTest
    @CsvSource({"/business, 409, SOLD_OUT, sold out",
            "/api, 409, SOLD_OUT, sold out",
            "/async, 409, SOLD_OUT, sold out",
            "/filter, 409, SOLD_OUT, sold out",
            "/bug, 500, INTERNAL_ERROR, An error occurred on the server",
            "/nowhere, 404, NOT_FOUND, No static resource nowhere."})
    void browsersGetTheErrorPageWithTheFieldsOfTheProblem(String path, int status, String code, String detail)
            throws Exception {
        HttpResponse<String> response = send("GET", path, CHROME, "en");

        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/html");
        assertThat(response.body()).startsWith("<h1>").contains("code=" + code + ",", "detail=" + detail,
                "status=" + status, "path=" + path).doesNotContain("secret");
    }

    @Test
    void dataIsInTheModelButReplacesNothing() throws Exception {
        assertThat(send("GET", "/business", CHROME, "ko").body()).contains("left=3", "path=/business")
                .doesNotContain("path=other");
    }

    @Test
    void headersAreKept() throws Exception {
        HttpResponse<String> response = send("POST", "/business", CHROME, "en");

        assertThat(response.statusCode()).isEqualTo(405);
        assertThat(response.headers().firstValue("Allow")).hasValue("GET");
        assertThat(response.body()).contains("code=METHOD_NOT_ALLOWED");
    }

    @Test
    void isReportedAndLoggedOnce(CapturedOutput output) throws Exception {
        send("GET", "/bug", CHROME, "en");
        send("GET", "/business", CHROME, "en");

        assertThat(reports).extracting(ErrorReport::path, ErrorReport::code)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("/bug", "INTERNAL_ERROR"));
        assertThat(reports.get(0).exception()).hasMessage("secret");
        for (int i = 0; i < 50 && !output.getAll().contains("GET /business 409"); i++) {
            Thread.sleep(50);
        }
        assertThat(output).containsOnlyOnce("GET /bug 500").containsOnlyOnce("GET /business 409")
                .containsPattern("GET /business 409 \\d+ms code=SOLD_OUT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"*/*", "application/json", "application/json, text/plain, */*",
            "application/json, text/html", "text/html;q=0.5, application/json", "image/png"})
    void scriptsStillGetJson(String accept) throws Exception {
        HttpResponse<String> response = send("GET", "/business", accept, "en");

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(response.body()).contains("\"code\":\"SOLD_OUT\"");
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
    static class App {

        /** Spring Boot shows the view with this name, like a template error.html. */
        @Bean
        View error() {
            return new View() {
                @Override
                public String getContentType() {
                    return "text/html;charset=UTF-8";
                }

                @Override
                public void render(@Nullable Map<String, ?> model, HttpServletRequest request,
                        jakarta.servlet.http.HttpServletResponse response) throws Exception {
                    response.setContentType(getContentType());
                    response.getWriter().write("<h1>" + new TreeMap<>(model));
                }
            };
        }

        @Bean
        List<ErrorReport> reports() {
            return new CopyOnWriteArrayList<>();
        }

        @Bean
        ErrorReporter reporter(List<ErrorReport> reports) {
            return reports::add;
        }

        @Bean
        FilterRegistrationBean<Filter> failingFilter() {
            return new FilterRegistrationBean<>((request, response, chain) -> {
                if (((HttpServletRequest) request).getRequestURI().equals("/filter")) {
                    throw new BusinessException(ShopError.SOLD_OUT);
                }
                chain.doFilter(request, response);
            });
        }
    }

    @Controller
    static class TestController {

        @GetMapping("/business")
        String business() {
            throw new BusinessException(ShopError.SOLD_OUT).data("left", 3).data("path", "other");
        }

        @GetMapping("/api")
        @ResponseBody
        Map<String, String> api() {
            throw new BusinessException(ShopError.SOLD_OUT);
        }

        @GetMapping("/async")
        Callable<String> async() {
            return () -> {
                throw new BusinessException(ShopError.SOLD_OUT);
            };
        }

        @GetMapping("/bug")
        String bug() {
            throw new IllegalStateException("secret");
        }
    }
}
