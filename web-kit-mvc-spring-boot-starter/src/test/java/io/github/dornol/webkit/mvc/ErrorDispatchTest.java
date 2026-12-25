package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;

/** Error dispatches need a real server; MockMvc does not perform them. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ErrorDispatchTest {

    private static final String SECRET = "jdbc-secret-detail";

    @LocalServerPort
    int port;

    private HttpResponse<String> send(String path, String accept, String language) throws Exception {
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("Accept", accept).header("Accept-Language", language).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @ParameterizedTest
    @CsvSource({"/throw, 500, INTERNAL_ERROR, An error occurred on the server",
            "/business, 403, TENANT_BLOCKED, Tenant is blocked",
            "/wrapped-business, 403, TENANT_BLOCKED, Tenant is blocked",
            "/send/400, 400, BAD_REQUEST, The request is not valid",
            "/send/401, 401, UNAUTHORIZED, Authentication is required",
            "/send/403, 403, FORBIDDEN, You do not have permission",
            "/send/404, 404, NOT_FOUND, ",
            "/send/503, 503, SERVICE_UNAVAILABLE, An error occurred on the server"})
    void filterErrorsUseTheSameFormat(String path, int status, String code, String detail) throws Exception {
        for (String accept : new String[] {"*/*", "application/json", "image/png"}) {
            HttpResponse<String> response = send(path, accept, "en");

            assertThat(response.statusCode()).isEqualTo(status);
            assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
            assertThat(response.body()).doesNotContain(SECRET);
            Map<String, Object> body = JsonPath.read(response.body(), "$");
            assertThat(body).containsEntry("status", status).containsEntry("code", code)
                    .containsEntry("instance", path).containsKey("title")
                    .doesNotContainKeys("timestamp", "path", "error", "traceId");
            assertThat(body.get("detail")).isEqualTo(detail);
        }
    }

    @Test
    void addsDataOfBusinessException() throws Exception {
        assertThat(send("/business", "*/*", "en").body()).contains("\"tenant\":\"t1\"");
    }

    @Test
    void usesLanguageOfRequest() throws Exception {
        assertThat(send("/throw", "*/*", "ko").body()).contains("서버에서 오류가 발생했습니다");
    }

    @Test
    void browsersStillGetHtml() throws Exception {
        HttpResponse<String> response = send("/throw", "text/html", "en");

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/html");
        assertThat(response.body()).contains("Whitelabel Error Page").doesNotContain(SECRET);
    }

    enum TenantError implements ErrorCode {
        TENANT_BLOCKED;

        @Override
        public ErrorType type() {
            return ErrorType.PERMISSION_DENIED;
        }

        @Override
        public String code() {
            return name();
        }

        @Override
        public String message() {
            return "Tenant is blocked";
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class App {

        @Bean
        FilterRegistrationBean<Filter> failingFilter() {
            return new FilterRegistrationBean<>((request, response, chain) -> {
                String path = ((HttpServletRequest) request).getRequestURI();
                if (path.startsWith("/send/")) {
                    ((HttpServletResponse) response).sendError(Integer.parseInt(path.substring(6)), SECRET);
                    return;
                }
                switch (path) {
                    case "/throw" -> throw new IllegalStateException(SECRET);
                    case "/business" -> throw new BusinessException(TenantError.TENANT_BLOCKED).data("tenant", "t1");
                    case "/wrapped-business" ->
                            throw new ServletException(new BusinessException(TenantError.TENANT_BLOCKED));
                    default -> chain.doFilter(request, response);
                }
            });
        }
    }
}
