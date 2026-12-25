package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.DispatcherType;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "web-kit.html-errors=true")
class HtmlSecurityErrorsTest {

    @LocalServerPort
    int port;

    private HttpResponse<String> send(String method, String accept) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/"))
                .method(method, HttpRequest.BodyPublishers.noBody()).header("Accept", accept).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void rejectedBrowsersGetTheErrorPage() throws Exception {
        HttpResponse<String> unauthenticated = send("GET", "text/html");
        HttpResponse<String> withoutCsrfToken = send("POST", "text/html");

        assertThat(unauthenticated.statusCode()).isEqualTo(401);
        assertThat(unauthenticated.headers().firstValue("WWW-Authenticate").orElseThrow()).startsWith("Bearer");
        assertThat(unauthenticated.body()).contains("<html>");
        assertThat(withoutCsrfToken.statusCode()).isEqualTo(403);
        assertThat(withoutCsrfToken.body()).contains("<html>");
    }

    @Test
    void scriptsStillGetJson() throws Exception {
        assertThat(send("GET", "*/*").body()).contains("\"code\":\"UNAUTHORIZED\"");
        assertThat(send("POST", "*/*").body()).contains("\"code\":\"FORBIDDEN\"");
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class App {

        @Bean
        SecurityFilterChain chain(HttpSecurity http, AuthenticationEntryPoint entryPoint,
                AccessDeniedHandler deniedHandler) throws Exception {
            return http.authorizeHttpRequests(requests -> requests
                            .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll().anyRequest().authenticated())
                    .exceptionHandling(handling -> handling
                            .authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler)).build();
        }
    }
}
